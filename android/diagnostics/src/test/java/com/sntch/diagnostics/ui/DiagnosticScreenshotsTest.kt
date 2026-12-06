package com.sntch.diagnostics.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.sntch.diagnostics.core.ConsoleEntry
import com.sntch.diagnostics.core.DiagnosticMode
import com.sntch.diagnostics.core.DiagnosticRunner
import com.sntch.diagnostics.core.DiagnosticSnapshot
import com.sntch.diagnostics.core.DiagnosticStage
import com.sntch.diagnostics.core.DiagnosticStatus
import com.sntch.diagnostics.core.PrimaryAction
import com.sntch.diagnostics.core.QrScanKind
import com.sntch.diagnostics.core.ScannedQr
import com.sntch.diagnostics.core.StageResult
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class DiagnosticScreenshotsTest {
    @Test
    fun captureNormalCameraAndFailureLayouts() {
        capture(
            "diagnostics-normal",
            DiagnosticSnapshot(),
            emptyList(),
        )
        capture(
            "diagnostics-camera-mode",
            DiagnosticSnapshot(
                mode = DiagnosticMode.SOFTWARE_FIXTURES,
                currentStage = DiagnosticStage.CONTROL_SCAN,
                currentStatus = DiagnosticStatus.RUNNING,
                operation = "Waiting for CONTROL QR",
                action = PrimaryAction.CANCEL,
                activeQrKind = QrScanKind.CONTROL,
            ),
            listOf(
                entry(
                    DiagnosticStage.CONTROL_SCAN,
                    DiagnosticStatus.RUNNING,
                    "Waiting for CONTROL QR. Camera permission is not granted in this render test.",
                ),
            ),
        )
        capture(
            "diagnostics-failed-test",
            DiagnosticSnapshot(
                mode = DiagnosticMode.SOFTWARE_FIXTURES,
                currentStage = DiagnosticStage.HTTPS_TRUST,
                currentStatus = DiagnosticStatus.FAIL,
                operation = "HTTPS v2 & trust",
                results = mapOf(
                    DiagnosticStage.HTTPS_TRUST to StageResult(
                        DiagnosticStage.HTTPS_TRUST,
                        DiagnosticStatus.FAIL,
                        "Screenshot preview only; no controller was tested. TLS trust verification failed.",
                    ),
                ),
                action = PrimaryAction.RETRY_FAILED,
                failureReason = "Screenshot preview only; no controller was tested. TLS trust verification failed.",
            ),
            listOf(
                entry(
                    DiagnosticStage.HTTPS_TRUST,
                    DiagnosticStatus.FAIL,
                    "Screenshot preview only; no controller was tested.",
                ),
            ),
        )
    }

    private fun capture(name: String, snapshot: DiagnosticSnapshot, console: List<ConsoleEntry>) {
        val runner = ScreenshotRunner(snapshot, console)
        val controller = Robolectric.buildActivity(DiagnosticScreenshotHost::class.java).setup()
        val activity = controller.get()
        activity.runOnUiThread { activity.show(runner) }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)

        val root = activity.window.decorView
        val metrics = activity.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val output = File("build/screenshots").apply { mkdirs() }
        File(output, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
        controller.pause().stop().destroy()
    }

    private fun entry(stage: DiagnosticStage, status: DiagnosticStatus, detail: String) =
        ConsoleEntry(
            timestamp = "2026-01-01T12:00:00.123Z",
            stage = stage,
            component = "screenshot-preview",
            operation = "render-state",
            status = status,
            detail = detail,
        )
}

private class ScreenshotRunner(
    initialSnapshot: DiagnosticSnapshot,
    initialConsole: List<ConsoleEntry>,
) : DiagnosticRunner {
    override val snapshot = MutableStateFlow(initialSnapshot)
    override val console = MutableStateFlow(initialConsole)
    override fun setMode(mode: DiagnosticMode, qualifiedSupervisionConfirmed: Boolean) = Unit
    override fun setWifiPin(pin: String) = Unit
    override fun start() = Unit
    override fun cancel() = Unit
    override fun continueAfterPrompt() = Unit
    override fun retryFailed() = Unit
    override fun restart() = Unit
    override fun submitQr(scan: ScannedQr) = Unit
}

private class DiagnosticScreenshotHost : ComponentActivity() {
    fun show(runner: DiagnosticRunner) {
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF087E78))) {
                DiagnosticsScreen(
                    runnerOverride = runner,
                    requestCameraPermissionAutomatically = false,
                )
            }
        }
    }
}
