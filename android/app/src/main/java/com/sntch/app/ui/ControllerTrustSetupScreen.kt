package com.sntch.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sntch.app.data.isValidHardwarePairingPin
import com.sntch.app.data.SessionWifiConnector
import com.sntch.app.design.CardSurface
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Notice
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.TopBar
import androidx.compose.ui.text.input.KeyboardType
import com.sntch.app.data.SessionWifiPermissionPolicy

private const val WifiPinAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

/** Scan an operator-generated public trust bundle; TLS is verified before credentials are sent. */
@Composable
fun ControllerTrustSetupScreen(
    onTrustReady: (trustJson: String, certificatePem: String) -> Unit,
    onBack: () -> Unit,
    error: String? = null,
    busy: Boolean = false,
) {
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var trustQr by remember { mutableStateOf<ControllerTrustQrBundle?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        if (granted) {
            scanning = true
            scanError = null
        } else {
            scanError = "Camera permission was denied. Allow camera access to scan the trusted setup QR."
        }
    }

    fun beginScan() {
        scanError = null
        if (cameraGranted) scanning = true
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    BackHandler(enabled = scanning) {
        scanning = false
    }

    if (scanning) {
        ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TopBar("Secure controller setup", onBack = { scanning = false })
            ScreenHeading(
                "Scan controller trust QR",
                "Scan the public trust-bundle QR delivered through an authorized enrollment handoff. A pairing or classroom QR does not establish TLS trust.",
            )
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                    .background(Sn.Ink),
            ) {
                if (cameraGranted) {
                    CameraQrPreview(
                        onCode = { raw ->
                            ContextCompat.getMainExecutor(context).execute {
                                if (scanning) {
                                    val bundle = parseControllerTrustQr(raw)
                                    if (bundle == null) {
                                        scanError = "This is not a valid SNTCH controller trust QR. Try the provisioned trust-bundle QR."
                                    } else {
                                        trustQr = bundle
                                        scanError = null
                                        scanning = false
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                QrScannerFrame(cameraGranted, Modifier.fillMaxSize())
            }
            Text(
                scanError ?: "Hold the complete controller trust QR inside the frame.",
                style = SntchType.Secondary,
            )
            Spacer(Modifier.weight(1f))
            if (!cameraGranted) {
                PrimaryButton("Allow camera", onClick = { cameraPermission.launch(Manifest.permission.CAMERA) })
            }
            GhostButton("Cancel", onClick = { scanning = false })
        }
        return
    }

    ScreenColumn(bottomPadding = 32.dp) {
        TopBar("Secure controller setup", onBack)
        Spacer(Modifier.height(10.dp))
        ScreenHeading(
            "Verify this SNTCH device",
            "Join the controller’s Wi-Fi, then scan the separate public certificate QR to verify its identity.",
        )
        Spacer(Modifier.height(10.dp))
        WifiConnectionCard()
        Spacer(Modifier.height(16.dp))
        GhostButton("Open Wi‑Fi settings", onClick = {
            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        }, enabled = !busy)
        Spacer(Modifier.height(16.dp))
        CardSurface {
            Text("Controller trust bundle", style = SntchType.RowTitle)
            Spacer(Modifier.height(4.dp))
            Text(
                trustQr?.let { "Trust QR scanned for ${it.hardwareId}" }
                    ?: "No controller trust QR scanned",
                style = SntchType.Secondary,
            )
            Spacer(Modifier.height(10.dp))
            GhostButton(
                if (trustQr == null) "Scan trust QR" else "Scan again",
                onClick = ::beginScan,
                enabled = !busy,
            )
        }
        Spacer(Modifier.height(12.dp))
        Notice(
            "Only trust a QR exported from the authenticated controller inventory. It must contain the registered public certificate and matching SHA-256 fingerprint; never scan a private key or pairing invitation here.",
        )
        ErrorText(scanError ?: error)
        PrimaryButton(
            "Validate device trust",
            enabled = trustQr != null && !busy,
            loading = busy,
            onClick = {
                val bundle = trustQr ?: return@PrimaryButton
                onTrustReady(bundle.trustJson, bundle.certificatePem)
            },
        )
    }
}

@Composable
fun WifiConnectionCard(
    compact: Boolean = false,
    verifying: Boolean = false,
    onConnected: () -> Unit = {},
    capturePin: Boolean = false,
    onPinReady: (String) -> Unit = {},
    initialPin: String? = null,
    autoJoinPin: String? = null,
    onAutoJoinConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var routeReady by remember { mutableStateOf(compact && SessionWifiConnector.hasControllerRoute()) }
    val currentOnConnected by rememberUpdatedState(onConnected)
    val currentOnPinReady by rememberUpdatedState(onPinReady)
    val currentOnAutoJoinConsumed by rememberUpdatedState(onAutoJoinConsumed)
    val active = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(Unit) {
        onDispose { active.set(false) }
    }
    fun reportStatus(message: String) {
        if (!active.get()) return
        status = message
        if (message.startsWith("Connected to SNTCH-EXAM") || message.startsWith("Wi-Fi route ready")) {
            if (capturePin && isValidHardwarePairingPin(pin)) currentOnPinReady(pin)
            pin = ""
            routeReady = true
            if (compact) status = null
            currentOnConnected()
        } else if (message.contains("disconnected", ignoreCase = true)) {
            routeReady = false
        }
    }
    val manualMode = SessionWifiPermissionPolicy.usesManualWifiSettings(Build.VERSION.SDK_INT)
    val wifiPermissionName = SessionWifiPermissionPolicy.runtimePermission(Build.VERSION.SDK_INT)
    val wifiPermissionGranted = wifiPermissionName == null ||
        ContextCompat.checkSelfPermission(context, wifiPermissionName) == PackageManager.PERMISSION_GRANTED
    val manualWifiSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (SessionWifiConnector.resumeManualWifiRouting(context)) {
            reportStatus("Wi-Fi route ready. Verifying the trusted SNTCH controller…")
        } else {
            status = "SNTCH-EXAM could not be confirmed. Turn on Android Location, join SNTCH-EXAM in Wi-Fi settings, then return here."
        }
    }
    fun joinWifi() {
        if (manualMode) {
            manualWifiSettings.launch(Intent(Settings.ACTION_WIFI_SETTINGS))
        } else {
            connectControllerWifi(context, pin, status = ::reportStatus)
        }
    }
    val wifiPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            joinWifi()
        } else {
            status = if (manualMode) {
                "Location permission was denied. Allow Location in Android settings so SNTCH can verify the Wi-Fi network you join."
            } else {
                "Nearby Wi-Fi permission was denied. Allow Nearby devices in Android settings to request the SNTCH Wi-Fi connection."
            }
        }
    }

    LaunchedEffect(initialPin) {
        if (initialPin != null && isValidHardwarePairingPin(initialPin)) pin = initialPin
    }
    LaunchedEffect(autoJoinPin) {
        val scannedPin = autoJoinPin?.takeIf(::isValidHardwarePairingPin) ?: return@LaunchedEffect
        pin = scannedPin
        if (wifiPermissionGranted) {
            joinWifi()
        } else if (wifiPermissionName != null) {
            wifiPermission.launch(wifiPermissionName)
        } else {
            joinWifi()
        }
        currentOnAutoJoinConsumed()
    }

    val joinForm: @Composable () -> Unit = {
        if (capturePin || (!manualMode && !(compact && routeReady))) {
            SntchField(
                "Wi-Fi PIN",
                pin,
                { pin = it.uppercase().filter { char -> char in WifiPinAlphabet }.take(8); status = null },
                placeholder = "8 letters and numbers from the TFT",
                keyboardType = KeyboardType.Ascii,
            )
        }
        PrimaryButton(
            when {
                compact && routeReady -> "Check controller"
                manualMode -> "Open Wi-Fi settings"
                else -> "Join SNTCH Wi-Fi"
            },
            enabled = !verifying && (
                compact && routeReady && (!capturePin || isValidHardwarePairingPin(pin)) ||
                    manualMode && (!capturePin || isValidHardwarePairingPin(pin)) ||
                    !manualMode && pin.length == 8
                ),
            onClick = {
                if (compact && routeReady) {
                    if (SessionWifiConnector.hasControllerRoute()) {
                        if (capturePin && isValidHardwarePairingPin(pin)) {
                            currentOnPinReady(pin)
                            pin = ""
                        }
                        currentOnConnected()
                    } else {
                        routeReady = false
                        status = "SNTCH Wi-Fi disconnected. Join again using the current PIN."
                    }
                } else if (wifiPermissionGranted) {
                    joinWifi()
                } else if (wifiPermissionName != null) {
                    wifiPermission.launch(wifiPermissionName)
                } else {
                    joinWifi()
                }
            },
        )
        status?.let { Text(it, style = SntchType.Secondary) }
    }
    if (compact) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { joinForm() }
    } else {
        CardSurface {
            Text("Connect by Wi-Fi", style = SntchType.RowTitle)
            Spacer(Modifier.height(4.dp))
            Text(
                if (manualMode) "Join SNTCH-EXAM in Android Wi-Fi settings, then return here."
                else "Enter the 8-character Wi-Fi PIN. Android handles network approval.",
                style = SntchType.Secondary,
            )
            Spacer(Modifier.height(10.dp))
            joinForm()
        }
    }
}

private fun connectControllerWifi(context: Context, pin: String, status: (String) -> Unit) {
    runCatching {
        SessionWifiConnector.connect(context, "SNTCH-EXAM", pin, status)
    }.onFailure {
        status(it.message ?: "Could not request the SNTCH Wi-Fi connection.")
    }
}
