package com.sntch.diagnostics.network

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.sntch.app.data.ControllerConnectionException
import com.sntch.app.data.ControllerConnectionStage
import com.sntch.app.data.ControllerTrust
import com.sntch.app.data.HardwareV2Api
import com.sntch.app.data.SessionWifiConnector
import com.sntch.app.data.SessionWifiPermissionPolicy
import com.sntch.app.ui.parseControllerTrustQr
import com.sntch.app.ui.parseHardwarePairingInvitation
import com.sntch.diagnostics.core.ConsoleEntry
import com.sntch.diagnostics.core.DiagnosticMode
import com.sntch.diagnostics.core.DiagnosticStage
import com.sntch.diagnostics.core.DiagnosticStatus
import com.sntch.diagnostics.core.ProbeContext
import com.sntch.diagnostics.core.ProbeResult
import com.sntch.diagnostics.core.StageProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Production-backed diagnostics for the controller's local-only Wi-Fi and HTTPS v2 connection.
 *
 * Live checks never use the default internet route and never accept a certificate supplied by
 * the controller as trust. The user must first select supervised live mode and approve Wi-Fi
 * through Android's controller Wi-Fi flow. The Wi-Fi PIN is transient; this probe does not
 * use teacher sign-in credentials.
 */
class NetworkStageProbe : StageProbe {
    override suspend fun execute(
        context: Context,
        stage: DiagnosticStage,
        inputs: ProbeContext,
        log: (ConsoleEntry) -> Unit,
    ): ProbeResult {
        if (stage !in NETWORK_STAGES) return blocked(stage, "This probe does not handle the requested stage.")
        if (stage == DiagnosticStage.APP_PERMISSIONS) return permissions(context, stage, log)
        if (inputs.mode != DiagnosticMode.SUPERVISED_LIVE) {
            return result(
                stage,
                DiagnosticStatus.BLOCKED,
                "Fixture-only mode: no live permissions, Wi-Fi, reachability, HTTPS, trust, or pairing result was measured.",
                log,
            )
        }

        return when (stage) {
            DiagnosticStage.APP_PERMISSIONS -> permissions(context, stage, log)
            DiagnosticStage.WIFI -> wifi(context, stage, inputs.wifiPin, log)
            DiagnosticStage.REACHABILITY,
            DiagnosticStage.HTTPS_TRUST,
            DiagnosticStage.RETRY_RECOVERY -> verifyHttps(context, stage, inputs, log)
            DiagnosticStage.PAIRING -> pairing(stage, log)
            else -> blocked(stage, "This probe does not handle the requested stage.")
        }
    }

    private fun permissions(
        context: Context,
        stage: DiagnosticStage,
        log: (ConsoleEntry) -> Unit,
    ): ProbeResult {
        val required = buildList {
            add("android.permission.INTERNET")
            add("android.permission.ACCESS_NETWORK_STATE")
            add("android.permission.CHANGE_NETWORK_STATE")
            add("android.permission.ACCESS_WIFI_STATE")
            add("android.permission.CHANGE_WIFI_STATE")
            add("android.permission.CAMERA")
            SessionWifiPermissionPolicy.runtimePermission(Build.VERSION.SDK_INT)?.let(::add)
        }
        val requested = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_PERMISSIONS,
            ).requestedPermissions.orEmpty().toSet()
        }.getOrDefault(emptySet())
        val missingManifest = required.filterNot(requested::contains)
        val deniedRuntime = required.filter {
            it == "android.permission.CAMERA" ||
                it == SessionWifiPermissionPolicy.runtimePermission(Build.VERSION.SDK_INT)
        }.filterNot { permission ->
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
        val details = buildList {
            if (missingManifest.isNotEmpty()) add("missing manifest permissions: ${missingManifest.joinToString()}")
            if (deniedRuntime.isNotEmpty()) add("runtime permissions denied: ${deniedRuntime.joinToString()}")
        }
        val passed = details.isEmpty()
        val status = if (passed) DiagnosticStatus.PASS else DiagnosticStatus.BLOCKED
        val appVersion = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "unknown" }
        val summary = buildString {
            append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}); app $appVersion. ")
            if (passed) append("Required network and camera permissions are declared and granted.")
            else append(details.joinToString("; "))
        }
        return result(stage, status, summary, log)
    }

    private suspend fun wifi(
        context: Context,
        stage: DiagnosticStage,
        wifiPin: String?,
        log: (ConsoleEntry) -> Unit,
    ): ProbeResult {
        SessionWifiConnector.initialize(context)
        if (!SessionWifiConnector.hasControllerRoute()) {
            if (wifiPin != null && wifiPin.matches(Regex("[A-HJ-NP-Z2-9]{8}"))) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    return result(
                        stage,
                        DiagnosticStatus.BLOCKED,
                        "Android ${Build.VERSION.RELEASE} requires Wi-Fi Settings. Join SNTCH-EXAM there, then retry diagnostics.",
                        log,
                    )
                }
                val connected = try {
                    // Let the production connector complete its 60-second Android approval window.
                    withTimeoutOrNull(65_000) {
                        suspendCancellableCoroutine { continuation ->
                            continuation.invokeOnCancellation { SessionWifiConnector.disconnect() }
                            SessionWifiConnector.connect(context, "SNTCH-EXAM", wifiPin) { status ->
                                if (!continuation.isActive) return@connect
                                val normalized = status.lowercase()
                                when {
                                    SessionWifiConnector.hasControllerRoute() -> {
                                        log(
                                            entry(
                                                stage,
                                                "production-wifi",
                                                "network callback",
                                                DiagnosticStatus.PASS,
                                                "Android approved the local-only controller route.",
                                            ),
                                        )
                                        continuation.resume(true)
                                    }
                                    normalized.contains("not approved") ||
                                        normalized.contains("unavailable") ||
                                        normalized.contains("denied") ||
                                        normalized.startsWith("timed out") ||
                                        normalized.startsWith("allow nearby") ||
                                        normalized.startsWith("turn on wi-fi") ||
                                        normalized.startsWith("could not") ||
                                        (normalized.contains("disconnected") && !normalized.contains("waiting") &&
                                            !normalized.contains("switches")) -> {
                                        log(
                                            entry(
                                                stage,
                                                "production-wifi",
                                                "network callback",
                                                DiagnosticStatus.FAIL,
                                                "Android did not provide the requested controller route.",
                                            ),
                                        )
                                        continuation.resume(false)
                                    }
                                    else -> log(
                                        entry(
                                            stage,
                                            "production-wifi",
                                            "network callback",
                                            DiagnosticStatus.RUNNING,
                                            "Waiting for Android's Wi-Fi approval and network handle.",
                                        ),
                                    )
                                }
                            }
                        }
                    }
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    false
                }
                return when (connected) {
                    true -> result(
                        stage,
                        DiagnosticStatus.PASS,
                        "Android-approved controller Wi-Fi route is active; no internet access is required.",
                        log,
                    )
                    false -> result(
                        stage,
                        DiagnosticStatus.FAIL,
                        "Android did not establish the controller Wi-Fi route. Check permissions and the displayed Wi-Fi PIN.",
                        log,
                    ).copy(credentialPrompt = "Check the controller's displayed Wi-Fi PIN. Then retry Android approval.")
                    null -> result(
                        stage,
                        DiagnosticStatus.BLOCKED,
                        "Android Wi-Fi approval timed out or is still pending. Approve the request, then retry.",
                        log,
                    ).copy(
                        credentialPrompt = "Approve the Android Wi-Fi request, then retry.",
                    )
                }
            }
            val summary = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                "No confirmed controller Wi-Fi route. Join SNTCH-EXAM in Android Wi-Fi settings using the displayed PIN."
            } else {
                "No Android-approved SNTCH-EXAM route is active. Request Android approval using the displayed Wi-Fi PIN."
            }
            return result(stage, DiagnosticStatus.BLOCKED, summary, log).copy(
                credentialPrompt = "Enter the controller's displayed 8-character Wi-Fi PIN.",
            )
        }
        return result(
            stage,
            DiagnosticStatus.PASS,
            "Android-approved controller Wi-Fi route is active; traffic remains local-only.",
            log,
        )
    }

    private suspend fun verifyHttps(
        context: Context,
        stage: DiagnosticStage,
        inputs: ProbeContext,
        log: (ConsoleEntry) -> Unit,
    ): ProbeResult {
        SessionWifiConnector.initialize(context)
        if (!SessionWifiConnector.hasControllerRoute()) {
            return result(
                stage,
                DiagnosticStatus.BLOCKED,
                "The approved controller Wi-Fi route is unavailable. Rejoin the controller Wi-Fi and retry.",
                log,
            ).copy(credentialPrompt = "If Android lost the route, enter the controller's displayed Wi-Fi PIN.")
        }

        val trust = loadTrust(inputs.trustQr)
            ?: return result(
                stage,
                DiagnosticStatus.BLOCKED,
                "HTTPS check not run: a valid operator-provisioned controller trust record is missing.",
                log,
            )
        val invitation = inputs.controlQr?.let(::parseHardwarePairingInvitation)
            ?: return result(
                stage,
                DiagnosticStatus.BLOCKED,
                "Controller check not run: a valid CONTROL invitation is missing.",
                log,
            )
        if (invitation.hardwareId != trust.hardwareId) {
            return result(
                stage,
                DiagnosticStatus.FAIL,
                "CONTROL invitation and operator trust identify different controllers.",
                log,
            )
        }
        val attempts = if (stage == DiagnosticStage.RETRY_RECOVERY) 2 else 1
        var completed = 0
        val start = System.nanoTime()
        return try {
            runInterruptible(Dispatchers.IO) {
                val api = HardwareV2Api(trust)
                repeat(attempts) { attempt ->
                    val operation = "Capabilities request ${attempt + 1}/$attempts"
                    val requestStart = System.nanoTime()
                    api.capabilities { connectionStage ->
                        val detail = when (connectionStage) {
                            ControllerConnectionStage.WIFI -> "Using the approved controller Wi-Fi route."
                            ControllerConnectionStage.REACHABILITY -> "Checking controller reachability on that route."
                            ControllerConnectionStage.TLS -> "Verifying the HTTPS certificate and controller trust."
                            ControllerConnectionStage.HTTPS -> "Receiving the controller HTTPS response."
                            ControllerConnectionStage.IDENTITY -> "Checking controller identity and protocol."
                            else -> "Checking the controller connection."
                        }
                        log(entry(stage, "production-v2", operation, DiagnosticStatus.RUNNING, detail))
                    }
                    completed++
                    log(entry(
                        stage, "production-v2", operation, DiagnosticStatus.PASS,
                        "Controller identity and HTTPS v2 verified.",
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - requestStart),
                    ))
                }
            }
            val duration = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
            result(
                stage,
                DiagnosticStatus.PASS,
                if (attempts == 1) "HTTPS v2, pinned trust, and controller identity were verified."
                else "Two consecutive read-only HTTPS v2 requests verified. App sign-in and transfers were not tested.",
                log,
            ).copy(nextOperation = "Verified in ${duration} ms")
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            val duration = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
            val diagnosis = diagnoseHttpsFailure(failure)
            result(
                stage,
                diagnosis.status,
                "Request ${completed + 1}/$attempts: ${diagnosis.summary}",
                log,
            ).copy(
                nextOperation = "Finished in ${duration} ms",
                credentialPrompt = if (diagnosis.status == DiagnosticStatus.BLOCKED) {
                    "If Android lost the route, enter the controller's displayed Wi-Fi PIN."
                } else null,
            )
        }
    }

    private fun pairing(stage: DiagnosticStage, log: (ConsoleEntry) -> Unit): ProbeResult =
        result(
            stage,
            DiagnosticStatus.BLOCKED,
            "Pairing was not attempted: this probe has no explicitly supplied operator PIN, current invitation, or authorized local installation credentials.",
            log,
        )

    private fun loadTrust(trustQr: String?): ControllerTrust? {
        // Separate app sandboxes do not share trust preferences. A public trust
        // QR is still validated before it can be used to pin the live peer.
        val scanned = trustQr?.let(::parseControllerTrustQr) ?: return null
        return runCatching {
            ControllerTrust.parse(org.json.JSONObject(scanned.trustJson), scanned.certificatePem)
        }.getOrNull()
    }

    internal fun diagnoseHttpsFailure(failure: Throwable): ProbeResult {
        val connection = generateSequence(failure) { it.cause }.take(8)
            .filterIsInstance<ControllerConnectionException>()
            .firstOrNull()
        if (failure is SecurityException || connection?.stage == ControllerConnectionStage.WIFI) {
            return ProbeResult(
                DiagnosticStatus.BLOCKED,
                "Approved controller Wi-Fi is unavailable. Check permissions, rejoin controller Wi-Fi, then retry.",
            )
        }
        val causes = connection?.causeTypes.orEmpty()
        val summary = when (connection?.stage) {
            ControllerConnectionStage.REACHABILITY -> reachabilityFailure(causes)
            ControllerConnectionStage.TLS ->
                "HTTPS trust failed. Check the phone's date and time and scan the matching operator trust QR."
            ControllerConnectionStage.IDENTITY ->
                "Controller identity or protocol verification failed. Check that CONTROL and operator trust are for this controller and that its firmware supports HTTPS v2."
            ControllerConnectionStage.HTTPS -> {
                val reason = when {
                    "SocketTimeoutException" in causes -> "The controller did not finish responding before the timeout."
                    "EOFException" in causes || "SocketException" in causes ->
                        "The HTTPS connection closed before the response completed."
                    else -> "The controller's HTTPS response was incomplete or invalid."
                }
                "$reason Wait for the controller to be ready and retry."
            }
            ControllerConnectionStage.AUTHENTICATION ->
                "The capability request was rejected. Check that the controller is running the expected HTTPS v2 firmware."
            else ->
                "Controller verification did not complete. Verify the controller is ready and retry."
        }
        return ProbeResult(DiagnosticStatus.FAIL, summary)
    }

    private fun reachabilityFailure(causes: List<String>): String {
        val reason = when {
            "SocketTimeoutException" in causes || "TimeoutException" in causes ->
                "connection timed out"
            "ConnectException" in causes ->
                "connection was refused or the controller port is closed"
            "NoRouteToHostException" in causes ->
                "the selected network has no route to the controller"
            "UnknownHostException" in causes ->
                "the controller endpoint could not be resolved"
            "ControllerWifiUnavailable" in causes ->
                "the approved local-only controller network is unavailable"
            else -> "the controller endpoint could not be reached"
        }
        return "Controller reachability failed: $reason. Confirm the controller is ready and the phone is on its Wi-Fi, then retry."
    }

    private fun result(
        stage: DiagnosticStage,
        status: DiagnosticStatus,
        summary: String,
        log: (ConsoleEntry) -> Unit,
    ): ProbeResult {
        log(entry(stage, "network-stage-probe", "check", status, summary))
        return ProbeResult(status, summary)
    }

    private fun entry(
        stage: DiagnosticStage,
        component: String,
        operation: String,
        status: DiagnosticStatus,
        detail: String,
        durationMs: Long? = null,
    ) = ConsoleEntry(
        timestamp = "",
        stage = stage,
        component = component,
        operation = operation,
        status = status,
        durationMs = durationMs,
        detail = detail,
    )

    private fun blocked(stage: DiagnosticStage, summary: String) =
        ProbeResult(DiagnosticStatus.BLOCKED, summary)

    private companion object {
        val NETWORK_STAGES = setOf(
            DiagnosticStage.APP_PERMISSIONS,
            DiagnosticStage.WIFI,
            DiagnosticStage.REACHABILITY,
            DiagnosticStage.HTTPS_TRUST,
            DiagnosticStage.PAIRING,
            DiagnosticStage.RETRY_RECOVERY,
        )
    }
}
