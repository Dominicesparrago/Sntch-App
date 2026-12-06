package com.sntch.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sntch.app.design.EmptyState
import com.sntch.app.design.Sn
import com.sntch.app.design.SnIcons
import com.sntch.app.design.SntchTabBar
import com.sntch.app.design.TabItem
import com.sntch.app.ui.teacher.TeacherConnectionHero
import com.sntch.app.ui.teacher.TeacherReferenceList
import com.sntch.app.ui.teacher.TeacherReferenceRow
import com.sntch.app.design.ConfirmSheet
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.LoadingState
import com.sntch.app.design.Notice
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchType
import com.sntch.app.design.TopBar
import java.util.Locale

@Composable
fun BuiltInAdminLoginScreen(
    busy: Boolean,
    error: String?,
    onAuthenticate: (username: String, password: CharArray) -> Unit,
    onBack: () -> Unit,
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val canSubmit = username.isNotBlank() && password.isNotEmpty() && !busy

    ScreenColumn(bottomPadding = 56.dp, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar("Administrator", onBack)
        Text("Hardware administrator", style = SntchType.PageTitle)
        Text(
            "Sign in to manage SNTCH devices. Teacher and student accounts are managed separately.",
            style = SntchType.Subtitle,
        )
        SntchField(
            label = "Username",
            value = username,
            onValueChange = { username = it.take(64) },
            placeholder = "Administrator username",
            imeAction = ImeAction.Next,
            isError = error != null,
            onImeAction = {},
        )
        SntchField(
            label = "Password",
            value = password,
            onValueChange = { password = it.take(128) },
            placeholder = "Password",
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            visualTransformation = PasswordVisualTransformation(),
            isError = error != null,
            onImeAction = {
                if (canSubmit) {
                    val submitted = password.toCharArray()
                    password = ""
                    onAuthenticate(username.trim(), submitted)
                }
            },
        )
        ErrorText(error)
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        PrimaryButton(
            text = "Sign in",
            onClick = {
                val submitted = password.toCharArray()
                password = ""
                onAuthenticate(username.trim(), submitted)
            },
            enabled = canSubmit,
            loading = busy,
        )
    }
}

/** A transient sign-in form. The key is passed to the caller once and never persisted here. */
@Composable
fun HardwareAdminLoginScreen(
    busy: Boolean,
    error: String?,
    onAuthenticate: (administratorKey: String) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    var key by remember { mutableStateOf("") }
    val valid = key.matches(Regex("[0-9a-fA-F]{64}"))

    ScreenColumn(bottomPadding = 56.dp, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar("Administrator", onBack)
        Text("Hardware administrator", style = SntchType.PageTitle)
        Text(
            "Sign in to manage SNTCH devices. Teacher and student accounts are managed separately.",
            style = SntchType.Subtitle,
        )
        SntchField(
            label = "Administrator key",
            value = key,
            onValueChange = { key = it.filterNot(Char::isWhitespace).take(64) },
            placeholder = "64-character key",
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done,
            visualTransformation = PasswordVisualTransformation(),
            helper = "Obtain this credential through the authorized offline provisioning process.",
            isError = error != null,
            onImeAction = {
                if (!busy && valid) {
                    val submitted = key
                    key = ""
                    onAuthenticate(submitted)
                }
            },
        )
        ErrorText(error)
        PrimaryButton(
            text = "Sign in",
            onClick = {
                val submitted = key
                key = ""
                onAuthenticate(submitted)
            },
            enabled = valid && !busy,
            loading = busy,
        )
    }
}

/**
 * Optional target check for an administrator who has already authenticated locally.
 * A CONTROL invitation only identifies a proposed device; it never authenticates
 * an administrator or establishes trust.
 */
@Composable
fun HardwareAdminControlScreen(
    trustedHardwareId: String,
    busy: Boolean,
    error: String?,
    onCheckTrustedIdentity: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var scanMessage by remember { mutableStateOf<String?>(null) }
    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraGranted = granted
        if (granted) {
            scanning = true
            scanMessage = null
        } else {
            scanMessage = "Camera permission was denied. You can still connect to trusted SNTCH Wi-Fi below."
        }
    }

    BackHandler(enabled = scanning) { scanning = false }

    if (scanning) {
        ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TopBar("CONTROL target check", onBack = { scanning = false })
            ScreenHeading(
                "Scan CONTROL QR",
                "This optional invitation is only a target hint. It does not grant administrator access or prove that the invitation is fresh.",
            )
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                    .background(Sn.Ink),
            ) {
                if (cameraGranted) {
                    CameraQrPreview(
                        onCode = { raw ->
                            val invitation = parseHardwarePairingInvitation(raw)
                            when {
                                invitation == null -> {
                                    scanMessage = "This is not a supported SNTCH CONTROL invitation. Try again."
                                }
                                invitation.hardwareId != trustedHardwareId -> {
                                    scanning = false
                                    scanMessage = "This CONTROL QR names a different device than the one already trusted on this phone."
                                }
                                else -> {
                                    scanning = false
                                    scanMessage = "QR target matches the provisioned device. Checking its live trusted identity…"
                                    onCheckTrustedIdentity()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                QrScannerFrame(cameraGranted, Modifier.fillMaxSize())
            }
            Text(
                scanMessage ?: if (cameraGranted) {
                    "Hold the controller’s CONTROL QR inside the frame."
                } else {
                    "Allow camera access to scan, or use the trusted Wi-Fi check."
                },
                style = SntchType.Secondary,
            )
            ErrorText(error)
            Spacer(Modifier.weight(1f))
            if (!cameraGranted) {
                PrimaryButton("Allow camera", onClick = {
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }, enabled = !busy)
            }
            GhostButton("Cancel", onClick = { scanning = false })
        }
        return
    }

    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar("CONTROL target check", onBack)
        ScreenHeading(
            "Check a controller target",
            "The trusted device is $trustedHardwareId. Scanning CONTROL is optional and never signs you in; the live certificate identity remains the authority.",
        )
        Notice(
            "A CONTROL QR is an invitation locator, not an administrator credential. This app does not verify invitation freshness. Administrator actions still require the administrator key over the provisioned, certificate-validated connection.",
        )
        PrimaryButton(
            "Scan CONTROL QR",
            onClick = {
                scanMessage = null
                cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                if (cameraGranted) scanning = true
                else cameraPermission.launch(Manifest.permission.CAMERA)
            },
            enabled = !busy,
        )
        Text(
            "Or join the already trusted controller’s Wi-Fi to check its live identity without a QR.",
            style = SntchType.Secondary,
        )
        WifiConnectionCard(onConnected = onCheckTrustedIdentity)
        ErrorText(error)
        scanMessage?.let { Notice(it) }
        if (busy) LoadingState("Checking the live certificate-validated controller identity…")
        GhostButton("Back to administrator", onClick = onBack, enabled = !busy)
    }
}

/** Only fields returned by the firmware admin-state contract are represented here. */
data class HardwareAdminState(
    val hardwareId: String,
    val protocol: Int,
    val storageHealthy: Boolean?,
    val associationCount: Int?,
    val freeHeapBytes: Long?,
    val storageUsedBytes: Long?,
    val storageTotalBytes: Long?,
    val resetReason: Int?,
)

/** The firmware's event ring contains only event name, uptime and HTTP status. */
data class HardwareAdminEvent(
    val name: String,
    val uptimeMs: Long,
    val status: Int,
)

@Composable
fun HardwareAdminDashboardScreen(
    state: HardwareAdminState?,
    events: List<HardwareAdminEvent>,
    loading: Boolean,
    busy: Boolean,
    error: String?,
    notice: String?,
    onRefresh: () -> Unit,
    onConnectDevice: () -> Unit,
    onControlTarget: (() -> Unit)?,
    onRestart: () -> Unit,
    onShutdown: () -> Unit,
    onSignOut: () -> Unit,
) {
    var confirmRestart by remember { mutableStateOf(false) }
    var confirmShutdown by remember { mutableStateOf(false) }

    var route by rememberSaveable { mutableStateOf("overview") }
    val tabs = remember {
        listOf(
            TabItem("overview", "Overview", SnIcons.Home),
            TabItem("devices", "Devices", SnIcons.Session),
            TabItem("diagnostics", "Diagnostics", SnIcons.Records),
            TabItem("settings", "Settings", SnIcons.Profile),
        )
    }

    Box(Modifier.fillMaxSize()) {
        ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (route) {
                "overview" -> {
                    ScreenHeading("Overview", "Hardware administrator")
                    TeacherConnectionHero(
                        connected = state != null && error == null,
                        title = when {
                            loading && state == null -> "Checking device"
                            state == null || error != null -> "No hardware connected"
                            else -> "Hardware connected"
                        },
                        description = state?.let { "${it.hardwareId} · Protocol ${it.protocol}" }
                            ?: "Connect an SNTCH device to view its diagnostics, configuration and firmware.",
                        buttonLabel = if (state != null && error == null) "Connection details" else "Refresh device status",
                        onClick = { if (state != null && error == null) route = "devices" else onRefresh() },
                    )
                    if (loading && state == null) LoadingState("Reading authenticated hardware status…")
                    if (state == null) {
                        GhostButton("Connect SNTCH device", onConnectDevice)
                    }
                    onControlTarget?.let {
                        GhostButton(
                            "Check CONTROL QR target",
                            onClick = it,
                            enabled = !busy && !loading,
                        )
                    }
                }
                "devices" -> {
                    ScreenHeading("Devices", "SNTCH devices authenticated on this phone.")
                    if (state == null) {
                        EmptyState(
                            "No device connected",
                            "Connect an SNTCH device to see its details.",
                            actionLabel = "Refresh",
                            onAction = onRefresh,
                        )
                    } else {
                        Text("Identity", style = SntchType.SectionLabel)
                        TeacherReferenceList {
                            TeacherReferenceRow("Device", state.hardwareId)
                            TeacherReferenceRow("Protocol", state.protocol.toString(), divider = true)
                        }
                        Text("Device actions", style = SntchType.SectionLabel)
                        TeacherReferenceList {
                            TeacherReferenceRow("Restart device", onClick = if (!busy) ({ confirmRestart = true }) else null)
                            TeacherReferenceRow("Safe software shutdown", divider = true, onClick = if (!busy) ({ confirmShutdown = true }) else null)
                        }
                    }
                }
                "diagnostics" -> {
                    ScreenHeading("Diagnostics", "Status reported by the authenticated controller.")
                    if (state == null) {
                        EmptyState("No diagnostics yet", "Connect a device to see its status, storage and logs.")
                    } else {
                        TeacherReferenceList {
                            TeacherReferenceRow(
                                "Storage health",
                                when (state.storageHealthy) {
                                    true -> "Healthy"
                                    false -> "Needs attention"
                                    null -> "Unknown"
                                },
                            )
                            TeacherReferenceRow("Associated Wi-Fi stations", state.associationCount?.toString() ?: "Unavailable", divider = true)
                            TeacherReferenceRow("Free heap", state.freeHeapBytes?.let(::formatAdminBytes) ?: "Unavailable", divider = true)
                            TeacherReferenceRow("microSD used", state.storageUsedBytes?.let(::formatAdminBytes) ?: "Unknown", divider = true)
                            TeacherReferenceRow("microSD capacity", state.storageTotalBytes?.let(::formatAdminBytes) ?: "Unknown", divider = true)
                            TeacherReferenceRow("Last reset reason", state.resetReason?.toString() ?: "Unavailable", divider = true)
                        }
                        GhostButton("View technical logs", onClick = { route = "logs" })
                    }
                }
                "logs" -> {
                    TopBar("Device", onBack = { route = "settings" })
                    ScreenHeading("Technical logs", "Events reported by the authenticated controller.")
                    if (events.isEmpty()) {
                        EmptyState("No events returned", "The event list may be empty after a controller restart.")
                    } else {
                        TeacherReferenceList {
                            events.forEachIndexed { index, event ->
                                TeacherReferenceRow(
                                    event.name,
                                    "${formatUptime(event.uptimeMs)} · HTTP ${event.status}",
                                    divider = index > 0,
                                )
                            }
                        }
                    }
                }
                "settings" -> {
                    ScreenHeading("Settings")
                    TeacherReferenceList {
                        TeacherReferenceRow("Technical logs", divider = true, onClick = { route = "logs" })
                        TeacherReferenceRow("Device registration", "Provisioned outside the mobile app", divider = true)
                        TeacherReferenceRow("Firmware updates", "Unavailable on this firmware", divider = true)
                        TeacherReferenceRow("Signal and socket diagnostics", "Unavailable on this firmware", divider = true)
                    }
                    WifiConnectionCard()
                    GhostButton("Refresh device status", onRefresh, enabled = !busy)
                    GhostButton("Sign out", onSignOut)
                }
            }
            ErrorText(error)
            if (notice != null) Notice(notice)
        }
        SntchTabBar(
            items = tabs,
            currentRoute = if (route == "logs") "settings" else route,
            onSelect = { route = it },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    ConfirmSheet(
        visible = confirmRestart,
        title = "Restart this controller?",
        message = "The firmware will preserve classroom data and restart its services. The connection will drop while it reboots.",
        confirmLabel = "Restart controller",
        onConfirm = { confirmRestart = false; onRestart() },
        onDismiss = { confirmRestart = false },
    )
    ConfirmSheet(
        visible = confirmShutdown,
        title = "Stop controller services?",
        message = "The firmware will close services and stop. This is a software shutdown; disconnect USB power only after the controller is safely stopped.",
        confirmLabel = "Stop services",
        destructive = true,
        onConfirm = { confirmShutdown = false; onShutdown() },
        onDismiss = { confirmShutdown = false },
    )
}

private fun formatAdminBytes(value: Long): String {
    if (value < 0) return "Unavailable"
    val units = listOf("B", "KiB", "MiB", "GiB")
    var amount = value.toDouble()
    var unit = 0
    while (amount >= 1024.0 && unit < units.lastIndex) {
        amount /= 1024.0
        unit++
    }
    return String.format(Locale.ROOT, if (unit == 0) "%.0f %s" else "%.1f %s", amount, units[unit])
}

private fun formatUptime(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0) / 1000)
    val minutes = seconds / 60
    val hours = minutes / 60
    return if (hours > 0) "${hours}h ${minutes % 60}m" else if (minutes > 0) "${minutes}m ${seconds % 60}s" else "${seconds}s"
}
