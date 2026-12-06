package com.sntch.diagnostics.core

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

enum class DiagnosticStage(val title: String) {
    APP_PERMISSIONS("Application & permissions"),
    CONTROL_SCAN("CONTROL QR"),
    CONTROLLER_TRUST_SCAN("Operator trust QR"),
    WIFI("Wi-Fi connection"),
    REACHABILITY("Controller reachability"),
    HTTPS_TRUST("HTTPS v2 & trust"),
    PAIRING("Controller pairing"),
    SESSION_SCAN("SESSION QR"),
    SESSION_ADMISSION("Session admission"),
    ACTIVITY_SCAN("ACTIVITY QR"),
    ACTIVITY_ACCEPTANCE("Activity acceptance"),
    ACTIVITY_RETRIEVAL("Activity retrieval"),
    SUBMISSION("Submission & receipt"),
    RETRY_RECOVERY("Retry & reconnection"),
}

enum class DiagnosticStatus {
    PENDING,
    RUNNING,
    PASS,
    FAIL,
    BLOCKED,
    SKIPPED,
}

enum class DiagnosticMode {
    SOFTWARE_FIXTURES,
    SUPERVISED_LIVE,
}

enum class QrScanKind {
    CONTROL,
    TRUST,
    SESSION,
    ACTIVITY,
}

enum class PrimaryAction {
    START,
    CANCEL,
    CONTINUE,
    RETRY_FAILED,
    RESTART,
}

data class StageResult(
    val stage: DiagnosticStage,
    val status: DiagnosticStatus,
    /** Safe to show in UI/logs; must not contain credentials, QR contents, or student data. */
    val summary: String,
    val durationMs: Long? = null,
)

data class DiagnosticSnapshot(
    val mode: DiagnosticMode = DiagnosticMode.SOFTWARE_FIXTURES,
    val currentStage: DiagnosticStage? = null,
    val currentStatus: DiagnosticStatus = DiagnosticStatus.PENDING,
    val operation: String = "Ready",
    val startedAtMs: Long? = null,
    val results: Map<DiagnosticStage, StageResult> = emptyMap(),
    val action: PrimaryAction = PrimaryAction.START,
    val activeQrKind: QrScanKind? = null,
    val failureReason: String? = null,
    val credentialPrompt: String? = null,
)

data class ConsoleEntry(
    val timestamp: String,
    val stage: DiagnosticStage,
    val component: String,
    val operation: String,
    val status: DiagnosticStatus,
    val durationMs: Long? = null,
    val detail: String = "",
)

data class ScannedQr(
    val kind: QrScanKind,
    /** Kept in memory only; callers must never log or persist raw payloads. */
    val rawPayload: String,
)

data class ProbeContext(
    val mode: DiagnosticMode,
    val controlQr: String? = null,
    val trustQr: String? = null,
    val sessionQr: String? = null,
    val activityQr: String? = null,
    /** Transient only; never add credentials to snapshots, console entries, or reports. */
    val wifiPin: String? = null,
)

data class ProbeResult(
    val status: DiagnosticStatus,
    val summary: String,
    val nextOperation: String? = null,
    val credentialPrompt: String? = null,
)

fun interface StageProbe {
    suspend fun execute(
        context: Context,
        stage: DiagnosticStage,
        inputs: ProbeContext,
        log: (ConsoleEntry) -> Unit,
    ): ProbeResult
}

interface DiagnosticRunner {
    val snapshot: StateFlow<DiagnosticSnapshot>
    val console: StateFlow<List<ConsoleEntry>>
    /** Live mode is opt-in and requires an explicit qualified-supervisor confirmation. */
    fun setMode(mode: DiagnosticMode, qualifiedSupervisionConfirmed: Boolean = false)
    fun setWifiPin(pin: String)
    fun start()
    fun cancel()
    fun continueAfterPrompt()
    fun retryFailed()
    fun restart()
    fun submitQr(scan: ScannedQr)
}
