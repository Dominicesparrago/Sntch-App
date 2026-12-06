package com.sntch.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sntch.app.data.ConnectionFailure
import com.sntch.app.data.ConnectionMonitor
import com.sntch.app.data.ConnectionStage
import com.sntch.app.data.ControllerConnectionException
import com.sntch.app.data.ControllerConnectionStage
import com.sntch.app.data.HardwareApiError
import com.sntch.app.data.HardwareCapabilities
import com.sntch.app.data.HardwareStorageStatus
import com.sntch.app.data.HardwareV2Repository
import com.sntch.app.data.TeacherHeartbeatStatus
import com.sntch.app.data.isValidHardwarePairingPin
import com.sntch.app.data.rejectsTeacherSession
import com.sntch.app.data.V2AdmissionState
import com.sntch.app.data.V2ClassroomState
import com.sntch.app.design.CardSurface
import com.sntch.app.design.ConfirmSheet
import com.sntch.app.design.EmptyState
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.KeyValueRow
import com.sntch.app.design.Notice
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SectionLabel
import com.sntch.app.design.SegmentedControl
import com.sntch.app.design.SmallButton
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.StatusWord
import com.sntch.app.design.Tone
import com.sntch.app.design.TopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal fun hardwareVerificationFailure(error: Exception): ConnectionStage = when (error) {
    is ConnectionFailure -> error.stage
    is ControllerConnectionException -> when (error.stage) {
        ControllerConnectionStage.WIFI -> ConnectionStage.WifiUnavailable
        ControllerConnectionStage.REACHABILITY -> ConnectionStage.ReachabilityFailed
        ControllerConnectionStage.HTTPS -> ConnectionStage.HttpsFailed
        ControllerConnectionStage.TLS -> ConnectionStage.TlsFailed
        ControllerConnectionStage.IDENTITY -> ConnectionStage.IdentityFailed
        ControllerConnectionStage.AUTHENTICATION -> ConnectionStage.AuthFailed
        ControllerConnectionStage.CONNECTED -> ConnectionStage.Unavailable
    }
    is HardwareApiError -> when {
        error.code.contains("INVITATION", ignoreCase = true) && error.code.contains("EXPIRED", ignoreCase = true) ->
            ConnectionStage.InvitationExpired
        error.status == 401 || error.status == 403 -> ConnectionStage.AuthFailed
        else -> ConnectionStage.Unavailable
    }
    else -> ConnectionStage.Unavailable
}

enum class TeacherHardwareEntry { Controls, Scan, Wifi }

/**
 * Teacher hardware workflow over HTTPS v2. Every action maps to a firmware
 * route. First pairing reuses the Wi-Fi PIN with the TFT invitation.
 */
@Composable
fun HardwareV2TeacherScreen(
    repo: HardwareV2Repository,
    localProfileId: String,
    onBack: () -> Unit,
    entry: TeacherHardwareEntry = TeacherHardwareEntry.Controls,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var trustPresent by remember { mutableStateOf(repo.trust() != null) }
    var paired by remember { mutableStateOf(repo.teacherPaired()) }
    var connection by remember { mutableStateOf<HardwareCapabilities?>(null) }
    var state by remember { mutableStateOf<V2ClassroomState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val heartbeatStatus by repo.teacherHeartbeatStatus.collectAsState()
    var teacherAuthRejected by remember { mutableStateOf(false) }
    var refreshFailed by remember { mutableStateOf(false) }
    var confirmEndRecovery by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wifiPin by remember { mutableStateOf("") }
    var pendingAutoJoinPin by remember { mutableStateOf<String?>(null) }
    var invitation by remember { mutableStateOf("") }
    var manualInvitation by rememberSaveable { mutableStateOf(false) }
    var classroomName by rememberSaveable { mutableStateOf("") }
    var enrollmentCode by rememberSaveable { mutableStateOf("") }
    var studentNumber by rememberSaveable { mutableStateOf("") }
    var issuedGrant by remember { mutableStateOf<String?>(null) }
    var issuedClassroom by remember { mutableStateOf("") }
    var branch by rememberSaveable(entry) { mutableStateOf(entry) }
    var wifiFromScanner by rememberSaveable(entry) { mutableStateOf(false) }
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var scanMessage by remember { mutableStateOf<String?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var wifiError by remember { mutableStateOf<String?>(null) }
    var verificationJob by remember { mutableStateOf<Job?>(null) }
    val verificationStage = remember { MutableStateFlow<ControllerConnectionStage?>(null) }
    val activeStage by verificationStage.collectAsState()
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        if (branch == TeacherHardwareEntry.Scan) {
            scanError = if (granted) null else "Camera access was denied. Allow access or use Wi-Fi instead."
        }
    }
    DisposableEffect(Unit) {
        onDispose { wifiPin = "" }
    }

    fun openWifi(fromScanner: Boolean = false) {
        wifiFromScanner = fromScanner
        wifiError = null
        scanError = null
        scanMessage = null
        branch = TeacherHardwareEntry.Wifi
    }

    fun leaveBranch() {
        verificationJob?.cancel()
        scanError = null
        scanMessage = null
        wifiError = null
        when {
            branch == TeacherHardwareEntry.Wifi && wifiFromScanner -> branch = TeacherHardwareEntry.Scan
            branch == entry -> {
                branch = TeacherHardwareEntry.Controls
                onBack()
            }
            else -> branch = TeacherHardwareEntry.Controls
        }
        wifiFromScanner = false
        pendingAutoJoinPin = null
    }

    fun perform(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val apiError = failure as? HardwareApiError
                if (apiError?.rejectsTeacherSession() == true || apiError?.code == "FRESH_PAIRING_REQUIRED") {
                    teacherAuthRejected = true
                }
                error = apiError?.let { api ->
                    teacherPairingFeedback(api.code, api.status)
                        ?: if (api.code.contains("INVITATION", ignoreCase = true) &&
                            api.code.contains("EXPIRED", ignoreCase = true)
                        ) {
                            invitation = ""
                            manualInvitation = false
                            "This CONTROL QR invitation has expired. Scan a fresh CONTROL QR to retry; Wi-Fi is still connected, so don’t re-enter its PIN."
                        } else {
                            api.message
                        }
                } ?: failure.message ?: "The controller rejected the request."
                if (apiError?.code.equals("PAIR_DENIED", ignoreCase = true)) {
                    invitation = ""
                    manualInvitation = false
                }
            } finally {
                busy = false
            }
        }
    }

    suspend fun refresh(retryTeacher: Boolean = false) {
        try {
            val verified = repo.teacherConnection(retryTeacher)
            teacherAuthRejected = false
            val classroom = if (verified.pairingOnlyMode || verified.recovery == "pending") null
                else repo.classroomState()
            state = classroom
            connection = verified
            refreshFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            refreshFailed = true
            if ((failure as? HardwareApiError)?.rejectsTeacherSession() == true) {
                teacherAuthRejected = true
            }
            throw failure
        } finally {
            paired = repo.teacherPaired()
        }
    }

    fun resumeSession() {
        if (repo.recoveryTimeVerified()) {
            perform {
                repo.recover(System.currentTimeMillis(), timeVerified = true)
                refresh()
            }
        } else {
            confirmEndRecovery = true
        }
    }

    suspend fun verifyAfterJoiningOrScanning(fromScan: Boolean) {
        if (busy) return
        busy = true
        error = null
        wifiError = null
        try {
            if (paired && !teacherAuthRejected) {
                try {
                    refresh()
                } catch (failure: HardwareApiError) {
                    if (!failure.rejectsTeacherSession() || invitation.isBlank()) throw failure
                }
            }
            if (!paired || teacherAuthRejected) {
                repo.verifyControllerIdentity { verificationStage.value = it }
                if (invitation.matches(Regex("[0-9a-f]{16}")) && isValidHardwarePairingPin(wifiPin)) {
                    repo.pairTeacher(localProfileId, wifiPin, invitation)
                    paired = true
                    wifiPin = ""
                    invitation = ""
                    manualInvitation = false
                    refresh()
                } else if (invitation.matches(Regex("[0-9a-f]{16}"))) {
                    scanMessage = "Controller identity verified. Enter the Wi-Fi PIN to finish pairing."
                } else {
                    scanMessage = "Controller identity verified. Scan the current CONTROL QR to pair."
                }
            }
            branch = TeacherHardwareEntry.Controls
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val apiError = failure as? HardwareApiError
            if (apiError != null) {
                error = teacherPairingFeedback(apiError.code, apiError.status)
                    ?: if (apiError.code.contains("INVITATION", ignoreCase = true) &&
                        apiError.code.contains("EXPIRED", ignoreCase = true)
                    ) {
                        invitation = ""
                        manualInvitation = false
                        "This CONTROL QR invitation has expired. Scan a fresh CONTROL QR; Wi-Fi is still connected."
                    } else {
                        apiError.message
                    }
                if (apiError.code.equals("PAIR_DENIED", ignoreCase = true)) {
                    invitation = ""
                    manualInvitation = false
                }
                branch = TeacherHardwareEntry.Controls
                return
            }
            val failedStage = hardwareVerificationFailure(failure)
            val diagnostic = linkUi(ConnectionMonitor.Status(stage = failedStage, detail = ""), "")
            if (fromScan && failedStage == ConnectionStage.WifiUnavailable) {
                openWifi(fromScanner = true)
                scanMessage = if (isValidHardwarePairingPin(wifiPin)) {
                    "Invitation and Wi-Fi PIN read. Requesting the SNTCH-EXAM connection…"
                } else {
                    "Invitation saved. Enter the Wi-Fi PIN and join SNTCH-EXAM to continue."
                }
            } else if (branch == TeacherHardwareEntry.Wifi) {
                wifiError = when (failedStage) {
                    ConnectionStage.WifiUnavailable -> "Controller Wi-Fi is unavailable. Join SNTCH-EXAM and try again."
                    ConnectionStage.ReachabilityFailed -> "The controller didn’t respond. Check that it’s on and try again."
                    ConnectionStage.TlsFailed, ConnectionStage.IdentityFailed ->
                        (failure as? ConnectionFailure)?.message ?: "${diagnostic.title}. ${diagnostic.detail}"
                    ConnectionStage.AuthFailed -> "The saved teacher sign-in was rejected. Return to hardware controls to pair again."
                    else -> "${diagnostic.title}. Check the controller and try again."
                }
            } else if (branch == TeacherHardwareEntry.Scan) {
                scanError = "${diagnostic.title}. ${diagnostic.detail}"
            } else {
                error = "${diagnostic.title}. ${diagnostic.detail}"
            }
        } finally {
            verificationStage.value = null
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        trustPresent = repo.trust() != null
        paired = repo.teacherPaired()
        if (paired && branch == TeacherHardwareEntry.Controls) {
            perform { refresh() }
        }
    }

    BackHandler(enabled = branch != TeacherHardwareEntry.Controls, onBack = ::leaveBranch)
    if (branch == TeacherHardwareEntry.Scan) {
        ScreenColumn(bottomPadding = 24.dp) {
            TeacherHardwareBranchBar("Scanner", onBack = ::leaveBranch)
            ScreenHeading(
                "Scan CONTROL QR",
                "Point the camera at the code on the SNTCH device.",
            )
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f)
                        .clip(RoundedCornerShape(20.dp)).background(Sn.Ink),
                ) {
                    if (cameraGranted && !busy) {
                        CameraQrPreview(
                            onCode = { raw ->
                                if (branch == TeacherHardwareEntry.Scan && verificationJob?.isActive != true) {
                                    val invitationQr = parseHardwarePairingInvitation(raw)
                                    val trustedHardwareId = repo.trust()?.hardwareId
                                    when {
                                        invitationQr == null -> {
                                            scanError = "That isn’t a SNTCH CONTROL QR. Try another code."
                                        }
                                        trustedHardwareId.isNullOrBlank() -> {
                                            scanError = "This app has no controller trust. Ask your SNTCH administrator."
                                        }
                                        invitationQr.hardwareId != trustedHardwareId -> {
                                            scanError = "QR shows ${invitationQr.hardwareId}. This app trusts $trustedHardwareId."
                                        }
                                        else -> {
                                            invitation = invitationQr.invitation
                                             wifiPin = invitationQr.pin.orEmpty()
                                             pendingAutoJoinPin = invitationQr.pin
                                            manualInvitation = false
                                            scanError = null
                                            scanMessage = null
                                            verificationJob = scope.launch { verifyAfterJoiningOrScanning(fromScan = true) }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    QrScannerFrame(cameraGranted, Modifier.fillMaxSize())
                }
            }
            Text(
                scanError ?: connectionProgress(activeStage) ?: if (cameraGranted) {
                    "Hold the CONTROL QR inside the frame."
                } else {
                    "Camera access is needed to scan the code."
                },
                style = SntchType.Secondary.copy(color = if (scanError == null) Sn.Forest else Sn.Danger),
                modifier = Modifier.fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .background(Sn.Card, RoundedCornerShape(8.dp))
                    .border(1.dp, Sn.Line, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
            if (!cameraGranted) {
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Allow camera", onClick = { cameraPermission.launch(Manifest.permission.CAMERA) })
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(
                    onClick = { openWifi(fromScanner = true) },
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        "Use Wi-Fi instead (if QR is not working)",
                        style = SntchType.RowTitle.copy(color = Sn.Forest, textDecoration = TextDecoration.Underline),
                    )
                }
            }
        }
        return
    }

    if (branch == TeacherHardwareEntry.Wifi) {
        ScreenColumn(bottomPadding = 24.dp) {
            TeacherHardwareBranchBar("Hardware", onBack = ::leaveBranch)
            ScreenHeading(
                "Connect with Wi-Fi",
                if (android.os.Build.VERSION.SDK_INT < 29) {
                    "Enter the 8-character PIN from the controller, then join SNTCH-EXAM."
                } else {
                    "Enter the 8-character PIN from the controller and approve the Wi-Fi connection in Android."
                },
            )
            scanMessage?.let { Text(it, style = SntchType.Secondary) }
            WifiConnectionCard(
                compact = true,
                verifying = busy,
                capturePin = true,
                onPinReady = { wifiPin = it },
                initialPin = wifiPin,
                autoJoinPin = pendingAutoJoinPin,
                onAutoJoinConsumed = { pendingAutoJoinPin = null },
                onConnected = {
                    if (branch == TeacherHardwareEntry.Wifi && !busy) {
                        verificationJob = scope.launch { verifyAfterJoiningOrScanning(fromScan = false) }
                    }
                },
            )
            if (busy) {
                Text(
                    connectionProgress(activeStage) ?: "Verifying the trusted controller…",
                    style = SntchType.Secondary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            wifiError?.let { message ->
                Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    ErrorText(message)
                }
            }
            GhostButton("Cancel", onClick = ::leaveBranch)
        }
        return
    }

    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar("Classroom hardware", onBack)
        ScreenHeading(
            if (trustPresent && !paired && invitation.isNotBlank()) "Pair with SNTCH" else "Connect to SNTCH",
        )
        connectionProgress(activeStage)?.let { Notice(it) }
        if (!trustPresent) {
            Notice("This app does not have the controller’s provisioned trust. Ask your SNTCH administrator to prepare this app before pairing.")
            GhostButton("Connect by Wi-Fi", onClick = { openWifi() }, enabled = !busy)
        } else if (!paired || teacherAuthRejected) {
            if (teacherAuthRejected) Notice("The controller rejected the saved sign-in. Reconnect this teacher device or scan the current CONTROL QR.")
            val canShowPairing = invitation.isNotBlank() || manualInvitation
            val scan: () -> Unit = {
                scanMessage = null
                scanError = null
                cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                branch = TeacherHardwareEntry.Scan
            }
            if (!canShowPairing) {
                PrimaryButton("Scan CONTROL QR", onClick = scan, enabled = !busy)
                GhostButton("Connect by Wi-Fi", onClick = { openWifi() }, enabled = !busy)
                TextButton(onClick = { manualInvitation = true }, enabled = !busy) {
                    Text("Enter invitation manually")
                }
            }
            if (canShowPairing) {
                Text(
                    if (com.sntch.app.data.SessionWifiConnector.hasControllerRoute()) {
                        if (isValidHardwarePairingPin(wifiPin)) {
                            "Wi-Fi is connected. Scan the current CONTROL QR to pair."
                        } else {
                            "Wi-Fi is connected. Enter its 8-character PIN once to pair."
                        }
                    } else {
                        "Scan the CONTROL QR, then enter the Wi-Fi PIN to join and pair."
                    },
                    style = SntchType.Secondary,
                )
                scanMessage?.let { Text(it, style = SntchType.Secondary) }
                if (manualInvitation) {
                    SntchField(
                        "Current invitation",
                        invitation,
                        { invitation = it.trim().lowercase().take(16); error = null },
                        placeholder = "16-character controller invitation",
                    )
                    PrimaryButton(
                        "Pair with invitation",
                        onClick = {
                            perform {
                                require(isValidHardwarePairingPin(wifiPin)) {
                                    "Enter the Wi-Fi PIN before pairing."
                                }
                                require(invitation.matches(Regex("[0-9a-f]{16}"))) {
                                    "Enter a valid current controller invitation."
                                }
                                repo.verifyControllerIdentity { verificationStage.value = it }
                                repo.pairTeacher(localProfileId, wifiPin, invitation)
                                paired = true
                                wifiPin = ""
                                invitation = ""
                                manualInvitation = false
                                refresh()
                            }
                        },
                        enabled = !busy && isValidHardwarePairingPin(wifiPin) &&
                            invitation.matches(Regex("[0-9a-f]{16}")),
                        loading = busy,
                    )
                }
                GhostButton("Scan again", onClick = scan, enabled = !busy)
                if (!com.sntch.app.data.SessionWifiConnector.hasControllerRoute() ||
                    !isValidHardwarePairingPin(wifiPin)
                ) {
                    TextButton(onClick = { openWifi() }, enabled = !busy) { Text("Enter Wi-Fi PIN") }
                }
            }
            GhostButton("Reconnect this teacher device", onClick = {
                perform {
                    if (paired) {
                        refresh(retryTeacher = true)
                    } else {
                        repo.pairTeacher(localProfileId, null, null)
                        refresh()
                    }
                }
            }, enabled = !busy)
        } else if (refreshFailed) {
            state?.let {
                Notice("Last verified classroom: ${it.activeCode.ifBlank { "No active classroom" }}. Retry to enable classroom actions.")
            }
            GhostButton("Retry connection", onClick = { perform { refresh(retryTeacher = true) } }, enabled = !busy)
            GhostButton("Connect by Wi-Fi", onClick = { openWifi() }, enabled = !busy)
        } else if (connection?.pairingOnlyMode == true) {
            CardSurface {
                KeyValueRow("Hardware", connection?.hardwareId.orEmpty())
                KeyValueRow("Connection", "Teacher connected · HTTPS verified", showDivider = false)
            }
            Notice(
                when (connection?.storageStatus) {
                    HardwareStorageStatus.UNKNOWN ->
                        "Controller storage health is unknown. Pairing and diagnostics remain available; classroom, run, and package actions stay blocked until health is confirmed."
                    HardwareStorageStatus.UNAVAILABLE ->
                        "Controller reports storage unavailable. Pairing and diagnostics remain available; classroom, run, and package actions are blocked."
                    HardwareStorageStatus.HEALTHY ->
                        "The controller is in pairing-only mode. Pairing and diagnostics remain available; classroom, run, and package actions are blocked."
                    null -> "Controller storage health has not been verified. Classroom, run, and package actions are blocked."
                },
            )
            GhostButton("Check connection", onClick = { perform { refresh() } }, enabled = !busy)
        } else if (connection?.recovery == "pending") {
            Notice("The controller has an interrupted classroom session. Resume it before opening classroom controls.")
            PrimaryButton("Resume session", onClick = ::resumeSession, enabled = !busy, loading = busy)
            GhostButton("Check connection", onClick = { perform { refresh() } }, enabled = !busy)
        } else if (connection == null) {
            if (error == null && activeStage == null) {
                Notice("The saved teacher session hasn’t been verified. Select Check connection to verify it.")
            }
            GhostButton("Join / reconnect using Wi-Fi", onClick = { openWifi() }, enabled = !busy)
            GhostButton("Check connection", onClick = { perform { refresh(retryTeacher = true) } }, enabled = !busy)
        } else {
            when (heartbeatStatus) {
                TeacherHeartbeatStatus.Idle, TeacherHeartbeatStatus.Verified -> Unit
                TeacherHeartbeatStatus.Unconfirmed -> Notice("The controller did not confirm its recovery checkpoint.")
                TeacherHeartbeatStatus.RecoveryPending ->
                    Notice("The controller has a session to recover. Refresh the connection to see recovery options.")
                TeacherHeartbeatStatus.ClockRejected ->
                    Notice("The controller rejected the phone’s clock sample. Check the phone’s date and time.")
            }
            state?.let { current ->
                CardSurface {
                    KeyValueRow("Hardware", repo.hardwareId())
                    KeyValueRow("Classroom code", current.activeCode.ifBlank { "No active classroom" })
                    KeyValueRow(
                        "Student transfer leases",
                        "${current.activeSlots}/5 active · ${current.waiting}/10 waiting",
                    )
                    KeyValueRow("Pending review", current.pending.toString())
                    KeyValueRow("Enrollment", if (current.enrollmentOpen) "Open" else "Closed")
                    KeyValueRow("Approval", if (current.autoApprove) "Auto-approve" else "Teacher review", showDivider = false)
                }
            }
            Notice(
                "Wi-Fi supports six total device associations, including the teacher; none is reserved. " +
                    "Associations are separate from the five student transfer leases. Coordinate student release and reconnect turns with the teacher.",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SmallButton("Refresh", onClick = { perform { refresh() } }, enabled = !busy)
                SmallButton(
                    if (state?.enrollmentOpen == true) "Close enrollment" else "Open enrollment",
                    onClick = {
                        perform {
                            state = repo.setEnrollment(state?.enrollmentOpen != true, null)
                        }
                    },
                    enabled = !busy,
                )
                SmallButton(
                    if (state?.autoApprove == true) "Manual approval" else "Auto-approve",
                    onClick = {
                        perform { state = repo.setEnrollment(null, state?.autoApprove != true) }
                    },
                    enabled = !busy,
                )
            }

            SectionLabel("Classrooms")
            if (state?.classrooms.isNullOrEmpty()) {
                SntchField(
                    "Classroom name",
                    classroomName,
                    { classroomName = it.take(64); error = null },
                    placeholder = "Grade 9 Science",
                )
                PrimaryButton("Create classroom", onClick = {
                    perform {
                        val created = repo.createClassroom(classroomName)
                        repo.openClassroom(created.id)
                        classroomName = ""
                        state = repo.classroomState()
                    }
                }, enabled = !busy, loading = busy)
            } else {
                state?.classrooms?.forEach { classroom ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(classroom.name, style = SntchType.RowTitle)
                            Text(
                                "${classroom.code}${if (classroom.id == state?.activeId) " · Active" else ""}",
                                style = SntchType.Secondary.copy(fontSize = 12.sp),
                            )
                        }
                        SmallButton("Open", onClick = {
                            perform {
                                repo.openClassroom(classroom.id)
                                state = repo.classroomState()
                            }
                        }, enabled = !busy)
                    }
                }
                if ((state?.classrooms?.size ?: 0) < 4) {
                    SntchField(
                        "Add another classroom",
                        classroomName,
                        { classroomName = it.take(64); error = null },
                        placeholder = "Grade 9 Science",
                    )
                    PrimaryButton(
                        "Create classroom",
                        onClick = {
                            perform {
                                val created = repo.createClassroom(classroomName)
                                repo.openClassroom(created.id)
                                classroomName = ""
                                state = repo.classroomState()
                            }
                        },
                        enabled = !busy && classroomName.isNotBlank(),
                        loading = busy,
                    )
                } else {
                    Notice("This controller supports up to four classrooms. Remove or archive one on the controller before adding another.")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SmallButton("Rotate code", onClick = {
                        perform { state = repo.rotateCode() }
                    }, enabled = !busy)
                    SmallButton("Resume session", onClick = ::resumeSession, enabled = !busy)
                }
            }

            SectionLabel("Admission review")
            val reviews = state?.reviews.orEmpty()
            if (reviews.isEmpty()) {
                Text("No pending reviews. New devices appear here when manual approval is on.", style = SntchType.Secondary.copy(fontSize = 13.sp))
            } else {
                reviews.forEach { review ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Student ${review.studentNumber}", style = SntchType.RowTitle)
                            Text(review.reason.replace('-', ' '), style = SntchType.Secondary.copy(fontSize = 12.sp))
                        }
                        SmallButton("Approve", onClick = {
                            perform {
                                repo.review(review.profileId, review.installationId, true)
                                state = repo.classroomState()
                            }
                        }, enabled = !busy)
                        SmallButton("Deny", onClick = {
                            perform {
                                repo.review(review.profileId, review.installationId, false)
                                state = repo.classroomState()
                            }
                        }, enabled = !busy)
                    }
                }
            }

            SectionLabel("Members")
            val members = state?.members.orEmpty().filter { !it.revoked }
            if (members.isEmpty()) {
                Text("No approved students yet.", style = SntchType.Secondary.copy(fontSize = 13.sp))
            } else {
                members.forEach { member ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Student ${member.studentNumber}", style = SntchType.RowTitle)
                            Text(member.profileId, style = SntchType.Secondary.copy(fontSize = 11.sp))
                        }
                        SmallButton("Revoke", onClick = {
                            perform {
                                repo.revoke(member.profileId)
                                state = repo.classroomState()
                            }
                        }, enabled = !busy)
                    }
                }
            }

            SectionLabel("Issue an invitation")
            SntchField(
                "Student enrollment code",
                enrollmentCode,
                { enrollmentCode = it.trim(); error = null },
                placeholder = "Shown on the student's Join screen",
            )
            SntchField(
                "Student number",
                studentNumber,
                { studentNumber = it.filter(Char::isDigit).take(20); error = null },
                placeholder = "001",
                keyboardType = KeyboardType.Number,
            )
            PrimaryButton("Issue grant", onClick = {
                val parsed = parseEnrollmentCode(enrollmentCode)
                perform {
                    requireNotNull(parsed) { "Enter the student's enrollment code." }
                    val grant = repo.grant(parsed.first, parsed.second, studentNumber)
                    issuedGrant = grant
                    issuedClassroom = state?.activeId.orEmpty()
                }
            }, enabled = !busy, loading = busy)
            issuedGrant?.let { grant ->
                CardSurface {
                Text("SESSION QR", style = SntchType.RowTitle)
                    Text(
                        "Scan or type this invitation on the student's Join screen. It expires in five minutes.",
                        style = SntchType.Secondary.copy(fontSize = 12.sp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        QrCode("SNTCH2|$issuedClassroom|$grant", 156.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(grant, style = SntchType.Secondary.copy(fontSize = 11.sp, color = Sn.Forest))
                }
            }
        }
        ErrorText(error)
        Text(
            "This screen uses only the controller's HTTPS v2 routes. Academic records remain on the classroom API until the firmware exposes them in v2.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }
    ConfirmSheet(
        visible = confirmEndRecovery,
        title = "End the interrupted session?",
        message = "This phone can't verify elapsed recovery time. Continuing may close the session and require a fresh CONTROL QR.",
        confirmLabel = "Continue without recovery",
        destructive = true,
        onConfirm = {
            confirmEndRecovery = false
            perform {
                repo.recover(System.currentTimeMillis(), timeVerified = false)
                refresh()
            }
        },
        onDismiss = { confirmEndRecovery = false },
    )
}

@Composable
private fun TeacherHardwareBranchBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onBack,
            modifier = Modifier.heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            Text("Back", style = SntchType.TopBarTitle)
        }
        Text(title, style = SntchType.TopBarTitle)
    }
}

/**
 * Student admission over HTTPS v2: present the enrollment code to the teacher,
 * then join with the teacher's invitation and wait for a transfer slot.
 */
@Composable
fun HardwareV2StudentScreen(
    repo: HardwareV2Repository,
    localProfileId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var admission by remember { mutableStateOf<V2AdmissionState?>(null) }
    var classroomId by rememberSaveable { mutableStateOf("") }
    var classroomCode by rememberSaveable { mutableStateOf("") }
    var invitation by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var scanMessage by remember { mutableStateOf<String?>(null) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        scanMessage = if (granted) {
            "Hold the classroom invitation inside the frame."
        } else {
            "Camera access was denied. You can enter the classroom ID and invitation manually."
        }
    }

    val myProfile = HardwareV2Repository.profileIdentifier(localProfileId)
    val myInstallation = remember { runCatching { repo.installationCode() }.getOrDefault("") }
    val enrollmentCode = "$myProfile.$myInstallation"

    fun perform(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try {
                block()
            } catch (failure: Exception) {
                error = failure.message ?: "The controller rejected the request."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (repo.studentAdmitted()) {
            classroomId = repo.savedClassroomId()
            runCatching { admission = repo.studentAdmission() }.onFailure { error = it.message }
        }
    }

    BackHandler(enabled = scanning) { scanning = false }
    if (scanning) {
        ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TopBar("Scanner", onBack = { scanning = false })
            ScreenHeading(
                "Scan SESSION QR",
                "Point the camera at the classroom admission invitation from your teacher.",
            )
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp)).background(Sn.Ink),
            ) {
                if (cameraGranted) {
                    CameraQrPreview(
                        onCode = { raw ->
                            ContextCompat.getMainExecutor(context).execute {
                                if (scanning) {
                                    val locator = parseClassroomLocator(raw)
                                    val parsed = parseSessionAdmissionQr(raw)
                                    when {
                                        locator != null -> {
                                            classroomCode = locator.classroomCode
                                            scanMessage = "Classroom locator scanned for ${locator.hardwareId}. It is not an enrollment grant; ask your teacher for your installation-specific grant."
                                            scanning = false
                                        }
                                        parsed == null -> {
                                            scanMessage = "That is not a classroom SESSION QR. Try again."
                                        }
                                        else -> {
                                            classroomId = parsed.first
                                            invitation = parsed.second
                                            scanMessage = "Enrollment grant scanned. Join promptly; grants expire after five minutes."
                                            scanning = false
                                        }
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
                scanMessage ?: if (cameraGranted) {
                    "Hold the classroom invitation inside the frame."
                } else {
                    "Allow camera access to scan a classroom invitation."
                },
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

    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar("Classroom hardware", onBack)
        ScreenHeading("Join by invitation", "Admission and transfer slots use the controller's HTTPS v2 session.")
        CardSurface {
            Text("Your enrollment code", style = SntchType.RowTitle)
            Text(
                "Enter this code on the teacher’s device to receive a SESSION QR. It identifies this installation only.",
                style = SntchType.Secondary.copy(fontSize = 12.sp),
            )
            Spacer(Modifier.height(8.dp))
            Text(enrollmentCode, style = SntchType.Secondary.copy(fontSize = 11.sp))
        }
        PrimaryButton(
            "Scan SESSION QR",
            onClick = {
                error = null
                scanMessage = null
                cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                scanning = true
            },
            enabled = !busy,
        )
        scanMessage?.let { Notice(it) }
        SntchField(
            "Classroom ID",
            classroomId,
            { classroomId = it.trim(); error = null },
            placeholder = "From your teacher",
        )
        SntchField(
            "Classroom locator code (optional)",
            classroomCode,
            { classroomCode = it.trim().uppercase(); error = null },
            placeholder = "SNT-XXXXXXXX · does not grant access",
        )
        SntchField(
            "Invitation",
            invitation,
            { invitation = it.trim(); error = null },
            placeholder = "Paste the invitation code or scan its QR",
        )
        PrimaryButton("Join classroom", onClick = {
            val payload = parseInvitation(invitation)
            perform {
                val target = payload?.first ?: classroomId
                val grant = payload?.second ?: invitation
                require(target.isNotBlank() && grant.isNotBlank()) { "Enter the classroom ID and invitation." }
                admission = repo.join(localProfileId, target, grant)
                classroomId = target
                invitation = ""
            }
        }, enabled = !busy, loading = busy)

        admission?.let { current ->
            SectionLabel("Admission")
            CardSurface {
                KeyValueRow("Classroom code", current.classroomCode.ifBlank { classroomId })
                KeyValueRow("Admission", current.admission)
                KeyValueRow("Transfer queue", current.queueState)
                if (current.position > 0) KeyValueRow("Waiting position", current.position.toString())
                if (current.purpose.isNotBlank()) KeyValueRow("Purpose", current.purpose)
                if (current.reason.isNotBlank()) KeyValueRow("Review reason", current.reason.replace('-', ' '), showDivider = false)
            }
            when {
                current.admission == "pending" -> Notice(
                    "Your request is waiting for teacher approval. Keep this screen open and check again later.",
                )
                current.queueState == "active" -> Notice("A transfer slot is active. Download or submit from the activity screen.")
                current.queueState == "waiting" -> Notice(
                    "You are in the waiting pool at position ${current.position}. Your request stays queued across a temporary disconnect; reconnect and check again when ready, or leave the queue.",
                )
            }
            if (current.admission == "authorized") {
                Notice(
                    "A transfer lease is not a Wi-Fi connection. The controller supports six total associations, including the teacher, with none reserved. Coordinate release/reconnect turns with your teacher; the app will not disconnect Wi-Fi automatically.",
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SmallButton("Check again", onClick = {
                    perform { admission = repo.studentAdmission() }
                }, enabled = !busy)
                if (current.queueState != "none") {
                    SmallButton("Leave queue", onClick = {
                        perform { admission = repo.cancelTransfer() }
                    }, enabled = !busy)
                }
            }
        }
        ErrorText(error)
        Text(
            "Admission only tells the controller this installation may use the classroom. Your academic profile and answers stay in the app.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }
}

data class ClassroomLocator(val hardwareId: String, val classroomCode: String)

/** Parses the documented public locator independently from any enrollment grant. */
fun parseClassroomLocator(raw: String): ClassroomLocator? {
    val match = Regex("^sntch://class/v2/([A-Za-z0-9_-]{1,32})/(SNT-[0-9A-F]{8})$")
        .matchEntire(raw.trim()) ?: return null
    return ClassroomLocator(match.groupValues[1], match.groupValues[2])
}

private fun parseInvitation(raw: String): Pair<String, String>? = parseSessionAdmissionQr(raw)

/** Accepts either a raw profile ID or the QR payload `SNTCH2E|profile|installation`. */
private fun parseEnrollmentCode(raw: String): Pair<String, String>? {
    val parts = raw.trim().split('|')
    if (parts.size == 3 && parts[0] == "SNTCH2E") return parts[1] to parts[2]
    val dotted = raw.trim().split('.')
    if (dotted.size == 2 && dotted.all { it.matches(Regex("[A-Za-z0-9_-]{1,32}")) }) {
        return dotted[0] to dotted[1]
    }
    return raw.trim().takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,32}")) }?.let { it to "" }
}
