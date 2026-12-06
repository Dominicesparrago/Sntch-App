package com.sntch.diagnostics.core

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

internal class DefaultDiagnosticRunner(
    private val context: Context,
    private val integration: DiagnosticIntegration,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val clock: () -> Long = System::currentTimeMillis,
) : DiagnosticRunner {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableSnapshot = MutableStateFlow(DiagnosticSnapshot())
    private val mutableConsole = MutableStateFlow<List<ConsoleEntry>>(emptyList())
    private val runGeneration = AtomicLong()
    private var selectedMode = DiagnosticMode.SOFTWARE_FIXTURES
    private var job: Job? = null
    private var qrWaiter: CompletableDeferred<ScannedQr>? = null
    private val qrValues = mutableMapOf<QrScanKind, String>()
    private var wifiPin: String? = null

    override val snapshot: StateFlow<DiagnosticSnapshot> = mutableSnapshot.asStateFlow()
    override val console: StateFlow<List<ConsoleEntry>> = mutableConsole.asStateFlow()

    override fun setMode(mode: DiagnosticMode, qualifiedSupervisionConfirmed: Boolean) {
        if (job?.isActive == true) {
            rejectMode("Mode cannot change while diagnostics are running")
            return
        }
        if (mode == DiagnosticMode.SUPERVISED_LIVE && !qualifiedSupervisionConfirmed) {
            rejectMode("Supervised live mode requires qualified-supervisor confirmation")
            return
        }
        if (selectedMode != mode) {
            qrValues.clear()
            wifiPin = null
        }
        selectedMode = mode
        mutableSnapshot.value = mutableSnapshot.value.copy(
            mode = selectedMode,
            operation = "Mode selected: ${selectedMode.name}",
            failureReason = null,
        )
        append(
            DiagnosticStage.APP_PERMISSIONS,
            "runner",
            "Mode selected",
            DiagnosticStatus.PASS,
            selectedMode.name,
        )
    }

    override fun setWifiPin(pin: String) {
        if (pin.matches(Regex("[A-HJ-NP-Z2-9]{8}"))) {
            wifiPin = pin
        } else {
            append(
                DiagnosticStage.WIFI,
                "runner",
                "Credential rejected",
                DiagnosticStatus.BLOCKED,
                "Wi-Fi PIN format is invalid; expected eight characters",
            )
        }
    }

    override fun start() {
        if (job?.isActive == true) return
        begin(retry = false)
    }

    override fun cancel() {
        if (job?.isActive != true) return
        runGeneration.incrementAndGet()
        qrWaiter?.cancel()
        qrWaiter = null
        job?.cancel()
        job = null
        wifiPin = null
        qrValues.clear()
        val old = mutableSnapshot.value
        mutableSnapshot.value = old.copy(
            currentStage = null,
            currentStatus = DiagnosticStatus.SKIPPED,
            operation = "Cancelled",
            action = PrimaryAction.RESTART,
            activeQrKind = null,
        )
        append(
            DiagnosticStage.APP_PERMISSIONS,
            "runner",
            "Cancellation",
            DiagnosticStatus.SKIPPED,
            "Run cancelled",
        )
    }

    override fun continueAfterPrompt() {
        // Prompt continuations are represented by a completed probe. Keep this
        // explicit action safe for clients that display a Continue button.
        val state = mutableSnapshot.value
        if (state.action == PrimaryAction.CONTINUE && state.activeQrKind == null) {
            state.currentStage?.let { stage ->
                val current = state.results[stage]
                if (current?.status == DiagnosticStatus.BLOCKED) retryFailed()
            }
        }
    }

    override fun retryFailed() {
        if (job?.isActive == true) return
        if (mutableSnapshot.value.results.values.none {
                it.status == DiagnosticStatus.FAIL || it.status == DiagnosticStatus.BLOCKED
            }) return
        begin(retry = true)
    }

    override fun restart() {
        if (job?.isActive == true) cancel()
        qrValues.clear()
        wifiPin = null
        mutableConsole.value = emptyList()
        mutableSnapshot.value = DiagnosticSnapshot(mode = selectedMode)
        start()
    }

    override fun submitQr(scan: ScannedQr) {
        val expected = mutableSnapshot.value.activeQrKind ?: return
        val waiter = qrWaiter ?: return
        if (scan.kind != expected) {
            append(
                stageFor(expected),
                "qr",
                "QR rejected",
                DiagnosticStatus.FAIL,
                "Scan the requested ${expected.name} QR",
            )
            return
        }
        val valid = runCatching { integration.isValidQr(scan.kind, scan.rawPayload) }.getOrDefault(false)
        if (!valid) {
            append(stageFor(expected), "qr", "QR validation", DiagnosticStatus.FAIL, "Invalid ${expected.name} QR")
            return
        }
        // The raw payload remains transiently in memory for probes only. It is
        // never copied into snapshots, logs, or reports.
        qrValues[scan.kind] = scan.rawPayload
        waiter.complete(scan.copy(rawPayload = ""))
    }

    private fun begin(retry: Boolean) {
        val generation = runGeneration.incrementAndGet()
        val preserved = if (retry) mutableSnapshot.value.results.toMutableMap() else mutableMapOf()
        if (selectedMode == DiagnosticMode.SUPERVISED_LIVE && networkStages.any { stage ->
                preserved[stage]?.status in setOf(DiagnosticStatus.BLOCKED, DiagnosticStatus.FAIL)
            }) {
            // A previous pass cannot prove that Android still has the same usable route.
            networkStages.forEach(preserved::remove)
        }
        val startedAt = if (retry) mutableSnapshot.value.startedAtMs ?: clock() else clock()
        mutableSnapshot.value = DiagnosticSnapshot(
            mode = selectedMode,
            startedAtMs = startedAt,
            results = preserved,
            action = PrimaryAction.CANCEL,
            failureReason = if (retry) mutableSnapshot.value.failureReason else null,
        )
        job = scope.launch {
            try {
                for (stage in DiagnosticStage.entries) {
                    if (runGeneration.get() != generation) return@launch
                    if (preserved[stage]?.status == DiagnosticStatus.PASS) continue
                    executeStage(stage, generation)
                }
                if (runGeneration.get() == generation) {
                    val results = mutableSnapshot.value.results
                    val failed = results.values.any {
                        it.status == DiagnosticStatus.FAIL || it.status == DiagnosticStatus.BLOCKED
                    }
                    mutableSnapshot.value = mutableSnapshot.value.copy(
                        currentStage = null,
                        currentStatus = if (failed) DiagnosticStatus.FAIL else DiagnosticStatus.PASS,
                        operation = if (failed) "Diagnostics completed with blocked or failed checks" else "Diagnostics completed",
                        action = if (failed) PrimaryAction.RETRY_FAILED else PrimaryAction.RESTART,
                        activeQrKind = null,
                    )
                }
            } catch (_: CancellationException) {
                // Cancellation is an expected lifecycle event.
            }
        }
    }

    private suspend fun executeStage(stage: DiagnosticStage, generation: Long) {
        val started = clock()
        val qrKind = qrKindFor(stage).takeUnless {
            it == QrScanKind.TRUST && selectedMode == DiagnosticMode.SOFTWARE_FIXTURES
        }
        mutableSnapshot.value = mutableSnapshot.value.copy(
            currentStage = stage,
            currentStatus = DiagnosticStatus.RUNNING,
            operation = if (qrKind != null) "Waiting for ${qrKind.name} QR" else "Running ${stage.title}",
            action = PrimaryAction.CANCEL,
            activeQrKind = qrKind,
            failureReason = null,
        )
        append(
            stage,
            "runner",
            if (qrKind != null) "QR scan started" else "Stage started",
            DiagnosticStatus.RUNNING,
            if (qrKind != null) "Waiting for a valid ${qrKind.name} QR." else "Running ${stage.title}.",
        )
        val result = if (stage == DiagnosticStage.CONTROLLER_TRUST_SCAN &&
            selectedMode == DiagnosticMode.SOFTWARE_FIXTURES
        ) {
            ProbeResult(
                DiagnosticStatus.SKIPPED,
                "Operator trust is not imported in fixture-only mode.",
            )
        } else if (qrKind != null) {
            val waiter = CompletableDeferred<ScannedQr>()
            qrWaiter = waiter
            try {
                waiter.await()
                ProbeResult(DiagnosticStatus.PASS, "${qrKind.name} QR validated")
            } finally {
                if (qrWaiter === waiter) qrWaiter = null
            }
        } else {
            val probe = integration.probes[stage]
            if (probe == null) {
                ProbeResult(
                    DiagnosticStatus.BLOCKED,
                    if (selectedMode == DiagnosticMode.SOFTWARE_FIXTURES)
                        "No software fixture is configured for this check"
                    else "Live integration is unavailable",
                )
            } else {
                val inputs = ProbeContext(
                    mode = selectedMode,
                    controlQr = qrValues[QrScanKind.CONTROL],
                    trustQr = qrValues[QrScanKind.TRUST],
                    sessionQr = qrValues[QrScanKind.SESSION],
                    activityQr = qrValues[QrScanKind.ACTIVITY],
                    wifiPin = wifiPin,
                )
                runCatching {
                    probe.execute(context, stage, inputs) { entry ->
                        if (runGeneration.get() != generation) return@execute
                        val blockFixtureNetworkPass =
                            selectedMode == DiagnosticMode.SOFTWARE_FIXTURES &&
                                entry.stage in liveVerificationStages &&
                                entry.status == DiagnosticStatus.PASS
                        append(
                            entry.stage,
                            entry.component,
                            if (blockFixtureNetworkPass) "Live check unavailable in software fixtures" else entry.operation,
                            if (blockFixtureNetworkPass) DiagnosticStatus.BLOCKED else entry.status,
                            if (blockFixtureNetworkPass) "Software fixtures cannot verify a live connection or workflow" else entry.detail,
                            entry.durationMs,
                        )
                    }
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    ProbeResult(
                        DiagnosticStatus.FAIL,
                        "Check failed safely (${DiagnosticText.exceptionType(error)}); details were sanitized.",
                    )
                }
            }
        }
        val finalResult = if (
            selectedMode == DiagnosticMode.SOFTWARE_FIXTURES &&
            stage in liveVerificationStages &&
            result.status == DiagnosticStatus.PASS
        ) {
            ProbeResult(
                DiagnosticStatus.BLOCKED,
                "Software fixtures cannot verify a live connection or workflow",
            )
        } else result
        if (runGeneration.get() != generation) return
        val duration = (clock() - started).coerceAtLeast(0)
        val safeSummary = DiagnosticText.sanitize(finalResult.summary).ifBlank { "No details available" }
        val stageResult = StageResult(stage, finalResult.status, safeSummary, duration)
        mutableSnapshot.value = mutableSnapshot.value.copy(
            currentStage = stage,
            currentStatus = finalResult.status,
            operation = DiagnosticText.sanitize(finalResult.nextOperation ?: stage.title),
            results = mutableSnapshot.value.results + (stage to stageResult),
            action = PrimaryAction.CANCEL,
            activeQrKind = null,
            failureReason = safeSummary.takeIf {
                finalResult.status == DiagnosticStatus.FAIL || finalResult.status == DiagnosticStatus.BLOCKED
            } ?: mutableSnapshot.value.failureReason,
            credentialPrompt = if (
                stage == DiagnosticStage.WIFI && finalResult.status == DiagnosticStatus.PASS
            ) {
                null
            } else {
                (finalResult.credentialPrompt ?: mutableSnapshot.value.credentialPrompt)
                    ?.let(DiagnosticText::sanitize)
            },
        )
        if (stage == DiagnosticStage.WIFI) wifiPin = null
        append(stage, "runner", "Stage complete", finalResult.status, safeSummary, duration)
    }

    private fun append(
        stage: DiagnosticStage,
        component: String,
        operation: String,
        status: DiagnosticStatus,
        detail: String,
        durationMs: Long? = null,
    ) {
        val entry = ConsoleEntry(
            timestamp = DiagnosticText.timestamp(clock()),
            stage = stage,
            component = DiagnosticText.sanitize(component),
            operation = DiagnosticText.sanitize(operation),
            status = status,
            durationMs = durationMs,
            detail = DiagnosticText.sanitize(detail),
        )
        mutableConsole.update { it + entry }
    }

    private fun rejectMode(reason: String) {
        mutableSnapshot.value = mutableSnapshot.value.copy(
            mode = selectedMode,
            operation = "Mode change rejected",
            failureReason = reason,
        )
        append(
            DiagnosticStage.APP_PERMISSIONS,
            "runner",
            "Mode selection rejected",
            DiagnosticStatus.BLOCKED,
            reason,
        )
    }

    private fun stageFor(kind: QrScanKind) = when (kind) {
        QrScanKind.CONTROL -> DiagnosticStage.CONTROL_SCAN
        QrScanKind.TRUST -> DiagnosticStage.CONTROLLER_TRUST_SCAN
        QrScanKind.SESSION -> DiagnosticStage.SESSION_SCAN
        QrScanKind.ACTIVITY -> DiagnosticStage.ACTIVITY_SCAN
    }

    private fun qrKindFor(stage: DiagnosticStage) = when (stage) {
        DiagnosticStage.CONTROL_SCAN -> QrScanKind.CONTROL
        DiagnosticStage.CONTROLLER_TRUST_SCAN -> QrScanKind.TRUST
        DiagnosticStage.SESSION_SCAN -> QrScanKind.SESSION
        DiagnosticStage.ACTIVITY_SCAN -> QrScanKind.ACTIVITY
        else -> null
    }

    private companion object {
        val networkStages = setOf(
            DiagnosticStage.WIFI,
            DiagnosticStage.REACHABILITY,
            DiagnosticStage.HTTPS_TRUST,
            DiagnosticStage.RETRY_RECOVERY,
        )
        val liveVerificationStages = setOf(
            DiagnosticStage.WIFI,
            DiagnosticStage.REACHABILITY,
            DiagnosticStage.HTTPS_TRUST,
            DiagnosticStage.PAIRING,
            DiagnosticStage.SESSION_ADMISSION,
            DiagnosticStage.ACTIVITY_ACCEPTANCE,
            DiagnosticStage.ACTIVITY_RETRIEVAL,
            DiagnosticStage.SUBMISSION,
            DiagnosticStage.RETRY_RECOVERY,
        )
    }
}
