package com.sntch.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import java.net.Inet4Address
import java.net.Proxy
import java.net.URL
import java.net.URLConnection

internal class ControllerWifiUnavailable(message: String) : IOException(message)

internal enum class SessionWifiCallbackEvent {
    REQUESTED,
    AVAILABLE,
    CAPABILITIES_CHANGED,
    IPV4_LINK_READY,
    IPV4_LINK_UNAVAILABLE,
    BLOCKED,
    UNBLOCKED,
    ROUTE_READY,
    ROUTE_NOT_READY,
    ROUTE_TIMEOUT,
    REQUEST_TIMEOUT,
    UNAVAILABLE,
    LOST,
    CANCELED,
    PERMISSION_DENIED,
    WIFI_DISABLED,
    REQUEST_FAILED,
    STALE_CALLBACK,
}

/** Process-local callback trace. Only fixed event names, sequence numbers, and elapsed time. */
internal data class SessionWifiCallbackDiagnostic(
    val requestId: Long,
    val event: SessionWifiCallbackEvent,
    val elapsedMs: Long,
)

/**
 * Requests Android's user-approved connection to the controller's local-only AP.
 * The passphrase is the full random WPA2 key shown as the TFT Wi-Fi PIN.
 */
object SessionWifiConnector {
    private const val SSID = "SNTCH-EXAM"
    private const val REQUEST_TIMEOUT_MS = 60_000
    private const val ROUTE_TIMEOUT_MS = 15_000L
    private const val MAX_CALLBACK_DIAGNOSTICS = 32
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var callback: ControllerNetworkCallback? = null
    private var manager: ConnectivityManager? = null
    private var wifiManager: WifiManager? = null
    private var manualWifiRoutingEnabled = true
    private var requestStatus: ((String) -> Unit)? = null
    private val lifecycle = SessionWifiLifecycle<Network>()
    private var lastRequestId = 0L
    private val callbackTrace = ArrayDeque<SessionWifiCallbackDiagnostic>()
    /** Kept only in memory for bounded retries; never persisted or logged. */
    private var activeSessionPin: String? = null
    private var retryCount = 0
    private val maxRetries = 3

    /** Makes an existing Android Settings connection discoverable on API 26–28 after a cold start. */
    @Synchronized
    fun initialize(context: Context) {
        if (manager != null) return
        val appContext = context.applicationContext
        manager = appContext.getSystemService(ConnectivityManager::class.java)
        wifiManager = appContext.getSystemService(WifiManager::class.java)
    }

    /**
     * Opens a connection through the controller Wi-Fi only when that network
     * was explicitly approved. Other callers (notably the AI gateway) keep
     * using Android's default internet route.
     */
    fun openControllerConnection(url: URL): URLConnection {
        val network = controllerNetwork() ?: throw ControllerWifiUnavailable(
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                "Join $SSID in Android Wi-Fi settings."
            } else {
                "The approved SNTCH controller Wi-Fi connection is not active."
            },
        )
        // Android uses this Network for both sockets and DNS; an app/default
        // proxy would send local controller traffic away from the approved AP.
        return try {
            network.openConnection(url, Proxy.NO_PROXY)
        } catch (_: SecurityException) {
            throw ControllerWifiUnavailable("Android did not allow use of the approved SNTCH Wi-Fi route.")
        }
    }

    fun hasControllerRoute(): Boolean = controllerNetwork() != null

    @Synchronized
    internal fun callbackDiagnostics(): List<SessionWifiCallbackDiagnostic> = callbackTrace.toList()

    /**
     * Enables network-specific routing after the user returns from Android
     * Wi-Fi Settings on API 26–28. It never binds the app's default route.
     */
    @Synchronized
    fun resumeManualWifiRouting(context: Context): Boolean {
        if (!SessionWifiPermissionPolicy.usesManualWifiSettings(Build.VERSION.SDK_INT)) return false
        initialize(context)
        manualWifiRoutingEnabled = true
        return hasControllerRoute()
    }

    @Synchronized
    fun connect(context: Context, ssid: String, passphrase: String, onStatus: (String) -> Unit) {
        require(ssid == SSID) { "This QR is not for the SNTCH controller network." }
        require(passphrase.matches(Regex("[A-HJ-NP-Z2-9]{8}"))) {
            "Enter the 8-character Wi-Fi PIN shown on the controller."
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onStatus("Automatic Wi-Fi setup requires Android 10 or newer. Open Wi-Fi settings and enter the PIN.")
            return
        }
        if (activeSessionPin != passphrase) cancelRequest()
        activeSessionPin = passphrase
        retryCount = 0
        connectInternal(context, passphrase, onStatus)
    }

    /**
     * Retries a lost session at most three times. The PIN is held only in memory;
     * after explicit disconnect (or process death) the caller must collect it again.
     */
    @Synchronized
    fun retry(context: Context, onStatus: (String) -> Unit) {
        initialize(context)
        if (hasControllerRoute()) {
            onStatus("Connected to $SSID Wi-Fi; verifying controller identity.")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onStatus("Join $SSID in Android Wi-Fi settings, then return to SNTCH.")
            return
        }
        if (callback != null) {
            onStatus("An Android Wi-Fi request is already active. Approve it or wait for it to finish.")
            return
        }
        val pin = activeSessionPin
        if (pin == null) {
            onStatus("Enter the current 8-character Wi-Fi PIN to reconnect.")
            return
        }
        if (retryCount >= maxRetries) {
            onStatus("Reconnect limit reached. Enter the current Wi-Fi PIN to try again.")
            return
        }
        connectInternal(context, pin, onStatus, isRetry = true)
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.Q)
    private fun connectInternal(
        context: Context,
        passphrase: String,
        onStatus: (String) -> Unit,
        isRetry: Boolean = false,
    ) {
        val appContext = context.applicationContext
        initialize(appContext)
        val connectivity = manager
        if (connectivity == null) {
            recordCallback(++lastRequestId, SessionWifiCallbackEvent.REQUEST_FAILED, 0L)
            onStatus("Could not access Android network services. Try again.")
            return
        }
        val requiredPermission = SessionWifiPermissionPolicy.runtimePermission(Build.VERSION.SDK_INT)
        if (requiredPermission != null &&
            appContext.checkSelfPermission(requiredPermission) != PackageManager.PERMISSION_GRANTED
        ) {
            cancelRequest()
            recordCallback(++lastRequestId, SessionWifiCallbackEvent.PERMISSION_DENIED, 0L)
            onStatus("Allow Nearby devices for SNTCH in Android app settings, then retry.")
            return
        }

        val activeCallback = callback
        if (activeCallback != null) {
            requestStatus = onStatus
            onStatus(
                if (activeCallback.routeReady) {
                    "Connected to $SSID Wi-Fi; verifying controller identity."
                } else {
                    "An Android Wi-Fi request is already active. Approve it or wait for it to finish."
                },
            )
            return
        }

        if (wifiManager?.isWifiEnabled == false) {
            recordCallback(++lastRequestId, SessionWifiCallbackEvent.WIFI_DISABLED, 0L)
            onStatus("Turn on Wi-Fi in Android settings, then retry.")
            return
        }

        val networkCallback = ControllerNetworkCallback(connectivity, ++lastRequestId)
        callback = networkCallback
        requestStatus = onStatus
        lifecycle.begin(networkCallback)
        try {
            val specifier = WifiNetworkSpecifier.Builder()
                .setSsid(SSID)
                .setWpa2Passphrase(passphrase)
                .build()
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specifier)
                .build()
            // The deadline includes discovery, user approval, and connection setup. Keep the
            // request registered after success so Android holds this local-only network.
            connectivity.requestNetwork(request, networkCallback, main, REQUEST_TIMEOUT_MS)
        } catch (_: SecurityException) {
            cancelRequest(SessionWifiCallbackEvent.PERMISSION_DENIED)
            onStatus(
                if (requiredPermission == SessionWifiPermissionPolicy.NearbyWifiDevices) {
                    "Android denied the Wi-Fi request. Check Nearby devices for SNTCH in Android app settings, then retry."
                } else {
                    "Android denied the Wi-Fi request. Check that Wi-Fi is enabled and retry with SNTCH open."
                },
            )
            return
        } catch (_: RuntimeException) {
            cancelRequest(SessionWifiCallbackEvent.REQUEST_FAILED)
            onStatus("Could not request the SNTCH Wi-Fi connection. Try again.")
            return
        }
        networkCallback.record(SessionWifiCallbackEvent.REQUESTED)
        if (isRetry) retryCount++
        onStatus("Approve Android’s connection request to join $SSID if prompted, then wait for Wi-Fi to connect.")
    }

    private class ControllerNetworkCallback(
        private val connectivity: ConnectivityManager,
        private val requestId: Long,
    ) : ConnectivityManager.NetworkCallback() {
        private val startedAt = SystemClock.elapsedRealtime()
        private var hasWifiCapabilities = false
        private var hasIpv4Link = false
        private var blocked: Boolean? = null
        var routeReady = false
            private set

        private val routeTimeout = Runnable {
            synchronized(SessionWifiConnector) {
                if (!lifecycle.isActive(this) || routeReady) return@synchronized
                val status = requestStatus
                cancelRequest(SessionWifiCallbackEvent.ROUTE_TIMEOUT)
                status?.invoke(
                    "$SSID is unavailable: Android connected but did not provide a usable Wi-Fi route. " +
                        "Check the controller and retry.",
                )
            }
        }

        override fun onAvailable(network: Network) {
            synchronized(SessionWifiConnector) {
                if (!lifecycle.isActive(this)) {
                    record(SessionWifiCallbackEvent.STALE_CALLBACK)
                    return
                }
                if (lifecycle.currentNetwork() == network) return
                lifecycle.available(this, network)
                val wasReady = routeReady
                routeReady = false
                hasWifiCapabilities = false
                hasIpv4Link = false
                blocked = null
                record(SessionWifiCallbackEvent.AVAILABLE)
                scheduleRouteTimeout()
                requestStatus?.invoke(
                    if (wasReady) "$SSID disconnected while Android switches Wi-Fi routes."
                    else "Android joined $SSID. Waiting for its local Wi-Fi route.",
                )
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            synchronized(SessionWifiConnector) {
                if (!isCurrent(network)) return
                hasWifiCapabilities = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                record(SessionWifiCallbackEvent.CAPABILITIES_CHANGED)
                updateRoute()
            }
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            synchronized(SessionWifiConnector) {
                if (!isCurrent(network)) return
                hasIpv4Link = linkProperties.hasUsableIpv4Route()
                record(
                    if (hasIpv4Link) SessionWifiCallbackEvent.IPV4_LINK_READY
                    else SessionWifiCallbackEvent.IPV4_LINK_UNAVAILABLE,
                )
                updateRoute()
            }
        }

        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            synchronized(SessionWifiConnector) {
                if (!isCurrent(network)) return
                this.blocked = blocked
                record(if (blocked) SessionWifiCallbackEvent.BLOCKED else SessionWifiCallbackEvent.UNBLOCKED)
                updateRoute()
            }
        }

        override fun onUnavailable() {
            synchronized(SessionWifiConnector) {
                if (!lifecycle.finish(this)) {
                    record(SessionWifiCallbackEvent.STALE_CALLBACK)
                    return
                }
                // Android has already released this request.
                val timedOut = elapsedMs() >= REQUEST_TIMEOUT_MS
                record(if (timedOut) SessionWifiCallbackEvent.REQUEST_TIMEOUT else SessionWifiCallbackEvent.UNAVAILABLE)
                val outcome = if (timedOut) "Timed out waiting for $SSID." else "$SSID is unavailable."
                clearRequest()?.invoke(
                    "$outcome Make sure the controller is on and nearby. Rescan its Wi-Fi QR " +
                        "or enter the current Wi-Fi PIN, then approve the Android prompt if shown. " +
                        "If Android has saved $SSID with an old PIN, forget it in Wi-Fi settings and retry here.",
                )
            }
        }

        override fun onLost(network: Network) {
            synchronized(SessionWifiConnector) {
                if (!lifecycle.loseAndFinish(this, network)) {
                    record(SessionWifiCallbackEvent.STALE_CALLBACK)
                    return
                }
                record(SessionWifiCallbackEvent.LOST)
                val status = clearRequest()
                unregister()
                status?.invoke(
                    "$SSID disconnected. The controller may have restarted. " +
                        "Scan its current CONTROL QR to refresh the PIN and invitation, then reconnect.",
                )
            }
        }

        private fun isCurrent(network: Network): Boolean {
            if (lifecycle.isActive(this) && lifecycle.currentNetwork() == network) return true
            record(SessionWifiCallbackEvent.STALE_CALLBACK)
            return false
        }

        private fun updateRoute() {
            // Android Q+ supplies initial capability, link, and blocked-state
            // callbacks after availability. Association alone does not grant a route.
            val ready = hasWifiCapabilities && hasIpv4Link && blocked == false
            if (ready == routeReady) return
            routeReady = ready
            if (ready) {
                stopRouteTimeout()
                record(SessionWifiCallbackEvent.ROUTE_READY)
                requestStatus?.invoke("Connected to $SSID. This network is local-only.")
            } else {
                scheduleRouteTimeout()
                record(SessionWifiCallbackEvent.ROUTE_NOT_READY)
                requestStatus?.invoke("$SSID disconnected from the local Wi-Fi route. Waiting for Android to restore it.")
            }
        }

        private fun scheduleRouteTimeout() {
            stopRouteTimeout()
            main.postDelayed(routeTimeout, ROUTE_TIMEOUT_MS)
        }

        fun stopRouteTimeout() {
            main.removeCallbacks(routeTimeout)
        }

        fun unregister() {
            runCatching { connectivity.unregisterNetworkCallback(this) }
        }

        fun record(event: SessionWifiCallbackEvent) {
            recordCallback(requestId, event, elapsedMs())
        }

        private fun elapsedMs(): Long = SystemClock.elapsedRealtime() - startedAt
    }

    private fun recordCallback(requestId: Long, event: SessionWifiCallbackEvent, elapsedMs: Long) {
        if (callbackTrace.size == MAX_CALLBACK_DIAGNOSTICS) callbackTrace.removeFirst()
        callbackTrace.addLast(SessionWifiCallbackDiagnostic(requestId, event, elapsedMs))
        Log.d("SntchConnection", "wifi_request=$requestId event=$event elapsed_ms=$elapsedMs")
    }

    @Synchronized
    fun disconnect() {
        cancelRequest()
        manualWifiRoutingEnabled = false
        activeSessionPin = null
        retryCount = 0
    }

    /** Cancels only the current Android request, preserving the in-memory session PIN. */
    private fun cancelRequest(event: SessionWifiCallbackEvent = SessionWifiCallbackEvent.CANCELED) {
        val oldCallback = callback
        lifecycle.disconnect()
        clearRequest()
        oldCallback?.record(event)
        oldCallback?.unregister()
    }

    private fun clearRequest(): ((String) -> Unit)? {
        callback?.stopRouteTimeout()
        callback = null
        return requestStatus.also { requestStatus = null }
    }

    @Synchronized
    private fun controllerNetwork(): Network? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return lifecycle.currentNetwork().takeIf { callback?.routeReady == true }
        }
        val connectivity = manager ?: return null
        if (!manualWifiRoutingEnabled) return null
        return runCatching {
            // These releases have a single Wi-Fi station. Reject an ambiguous match or a VPN.
            @Suppress("DEPRECATION")
            val candidate = connectivity.allNetworks.singleOrNull { network ->
                val capabilities = connectivity.getNetworkCapabilities(network) ?: return@singleOrNull false
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                    connectivity.getLinkProperties(network)?.hasUsableIpv4Route() == true
            } ?: return@runCatching null
            @Suppress("DEPRECATION")
            val ssid = wifiManager?.connectionInfo?.ssid
            candidate.takeIf { ssid?.trim('"') == SSID }
        }.getOrNull()
    }

    private fun LinkProperties.hasUsableIpv4Route(): Boolean {
        val hasAddress = linkAddresses.any { link ->
            val address = link.address
            address is Inet4Address && !address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isLinkLocalAddress
        }
        return hasAddress && routes.any { it.destination.address is Inet4Address }
    }
}

/** Small state holder that rejects callbacks from superseded requests and networks. */
internal class SessionWifiLifecycle<N : Any> {
    private var activeRequest: Any? = null
    private var network: N? = null

    @Synchronized
    fun begin(request: Any) {
        activeRequest = request
        network = null
    }

    @Synchronized
    fun isActive(request: Any): Boolean = activeRequest === request

    @Synchronized
    fun available(request: Any, availableNetwork: N): Boolean {
        if (activeRequest !== request) return false
        network = availableNetwork
        return true
    }

    /** A lost active network is terminal for its callback; a fresh request is required. */
    @Synchronized
    fun loseAndFinish(request: Any, lostNetwork: N): Boolean {
        if (activeRequest !== request || network != lostNetwork) return false
        activeRequest = null
        network = null
        return true
    }

    @Synchronized
    fun finish(request: Any): Boolean {
        if (activeRequest !== request) return false
        activeRequest = null
        network = null
        return true
    }

    @Synchronized
    fun disconnect() {
        activeRequest = null
        network = null
    }

    @Synchronized
    fun currentNetwork(): N? = network
}
