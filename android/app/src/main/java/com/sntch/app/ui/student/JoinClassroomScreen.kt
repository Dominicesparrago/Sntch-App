package com.sntch.app.ui.student

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sntch.app.data.validSessionCode
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.Sn
import com.sntch.app.design.SntchField
import com.sntch.app.ui.CameraQrPreview
import com.sntch.app.ui.QrScannerFrame
import com.sntch.app.ui.StudentVm
import com.sntch.app.ui.parseLegacySessionQr
import java.util.Locale

@Composable
fun JoinClassroomScreen(
    vm: StudentVm,
    openScanner: Boolean = false,
    onJoined: () -> Unit,
    onHardware: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var scanner by rememberSaveable { mutableStateOf(openScanner) }
    var code by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraGranted by rememberSaveable {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var attemptedJoin by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        message = if (granted) null else "Camera permission is off. You can enter the session code manually."
    }
    LaunchedEffect(openScanner) {
        if (openScanner) scanner = true
    }
    fun closeScanner() {
        scanner = false
        message = null
    }
    BackHandler(enabled = scanner) { closeScanner() }

    fun join() {
        if (vm.busy) return
        val number = vm.studentNumber.trim()
        message = when {
            number.isBlank() -> "Sign in with your student profile before joining."
            !validSessionCode(code) -> "Enter the session code shown by your teacher."
            else -> null
        }
        if (message == null) {
            attemptedJoin = true
            vm.signIn(number, code, offlineOk = false) { onJoined() }
        }
    }

    if (scanner) {
        StudentView {
            StudentTop("Scanner", ::closeScanner)
            StudentHeader("Scan SESSION QR", "Reusable session codes remain available for manual entry.")
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp)).background(Sn.Ink)) {
                    if (cameraGranted) {
                        CameraQrPreview(
                            onCode = { value ->
                                ContextCompat.getMainExecutor(context).execute {
                                    if (scanner) {
                                        val recognized = parseLegacySessionQr(value)
                                        if (recognized == null) {
                                            message = "That is not a SESSION QR. ACTIVITY QR is only for assigned activities."
                                        } else {
                                            code = recognized
                                            closeScanner()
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
                message ?: if (cameraGranted) "Looking for a classroom QR code." else "Allow camera access to scan a classroom code.",
                style = StudentHelp,
            )
            Spacer(Modifier.weight(1f))
            if (!cameraGranted) {
                PrimaryButton("Allow camera", onClick = { permission.launch(Manifest.permission.CAMERA) })
            }
        }
        return
    }

    StudentView {
        StudentHeader("Join classroom", "Use your teacher’s current classroom invitation when available.")
        if (onHardware != null) {
            PrimaryButton("Join with HTTPS v2 invitation", onClick = onHardware)
            Text(
                "Recommended for current hardware: admission and teacher approval are handled through the secure v2 flow.",
                style = StudentHelp,
            )
        }
        StudentSection("Legacy session-code fallback")
        Text(
            "Use this only when your teacher provides a legacy classroom session code. It does not start HTTPS v2 admission.",
            style = StudentHelp,
        )
            GhostButton("Scan SESSION QR", onClick = {
            message = null
            cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            scanner = true
        }, enabled = !vm.busy)
        SntchField(
            label = "Session code",
            value = code,
            onValueChange = {
                code = it.uppercase(Locale.ROOT).filter { char -> char in 'A'..'Z' || char in '0'..'9' || char == '-' }.take(8)
                message = null
                attemptedJoin = false
            },
            placeholder = "SNT-XXXX",
            onImeAction = ::join,
        )
        Text("Enter the legacy code displayed by your teacher or classroom controller.", style = StudentHelp)
        if (message != null || attemptedJoin && vm.error != null) ErrorText(message ?: vm.error)
        Spacer(Modifier.weight(1f))
        PrimaryButton("Join legacy classroom", ::join, enabled = !vm.busy, loading = vm.busy)
    }
}
