package com.sntch.app.data

/**
 * Runtime permissions needed to select the controller's local Wi-Fi network.
 *
 * On Android 10–12L, this flow submits a local-only request through
 * ConnectivityManager and lets the system discover and select the network.
 * It does not read scan results or the connected SSID, which are subject to
 * location permissions. Android 13+ uses the app's Nearby devices permission
 * for Wi-Fi setup. Android 8.1–9 need location access because the app reads
 * the connected SSID after the user joins in Settings.
 */
internal object SessionWifiPermissionPolicy {
    const val NearbyWifiDevices = "android.permission.NEARBY_WIFI_DEVICES"
    const val FineLocation = "android.permission.ACCESS_FINE_LOCATION"

    fun runtimePermission(apiLevel: Int): String? =
        when {
            apiLevel >= 33 -> NearbyWifiDevices
            apiLevel in 27..28 -> FineLocation
            else -> null
        }

    fun usesManualWifiSettings(apiLevel: Int): Boolean = apiLevel < 29
}
