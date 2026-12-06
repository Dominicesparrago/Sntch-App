package com.sntch.diagnostics.core

import android.content.ContextWrapper
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test

class DiagnosticRunnerTest {
    private fun runner(
        probes: Map<DiagnosticStage, StageProbe> = emptyMap(),
        validator: (QrScanKind, String) -> Boolean = { _, value -> value.startsWith("valid-") },
    ) = DefaultDiagnosticRunner(
        context = ContextWrapper(null),
        integration = object : DiagnosticIntegration {
            override fun isValidQr(kind: QrScanKind, rawPayload: String) = validator(kind, rawPayload)
            override val probes = probes
        },
        dispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun waitsForEachQrAndRunsStagesInContractOrder() {
        val executed = mutableListOf<DiagnosticStage>()
        val probes = DiagnosticStage.entries.filterNot {
            it == DiagnosticStage.CONTROL_SCAN || it == DiagnosticStage.CONTROLLER_TRUST_SCAN ||
                it == DiagnosticStage.SESSION_SCAN ||
                it == DiagnosticStage.ACTIVITY_SCAN
        }.associateWith { stage ->
            StageProbe { _, _, _, _ ->
                executed += stage
                ProbeResult(DiagnosticStatus.PASS, "Check passed")
            }
        }
        val runner = runner(probes)
        runner.setMode(DiagnosticMode.SUPERVISED_LIVE, qualifiedSupervisionConfirmed = true)

        runner.start()
        assertEquals(DiagnosticStage.CONTROL_SCAN, runner.snapshot.value.currentStage)
        assertEquals(QrScanKind.CONTROL, runner.snapshot.value.activeQrKind)

        runner.submitQr(ScannedQr(QrScanKind.SESSION, "wrong-kind"))
        assertEquals(QrScanKind.CONTROL, runner.snapshot.value.activeQrKind)
        runner.submitQr(ScannedQr(QrScanKind.CONTROL, "invalid-control"))
        assertEquals(QrScanKind.CONTROL, runner.snapshot.value.activeQrKind)
        runner.submitQr(ScannedQr(QrScanKind.CONTROL, "valid-control"))
        assertEquals(DiagnosticStage.CONTROLLER_TRUST_SCAN, runner.snapshot.value.currentStage)
        assertEquals(QrScanKind.TRUST, runner.snapshot.value.activeQrKind)
        runner.submitQr(ScannedQr(QrScanKind.TRUST, "valid-trust"))
        assertEquals(DiagnosticStage.SESSION_SCAN, runner.snapshot.value.currentStage)
        assertEquals(QrScanKind.SESSION, runner.snapshot.value.activeQrKind)

        runner.submitQr(ScannedQr(QrScanKind.SESSION, "valid-session"))
        assertEquals(DiagnosticStage.ACTIVITY_SCAN, runner.snapshot.value.currentStage)
        runner.submitQr(ScannedQr(QrScanKind.ACTIVITY, "valid-activity"))

        assertEquals(DiagnosticStage.entries.filterNot {
            it == DiagnosticStage.CONTROL_SCAN || it == DiagnosticStage.SESSION_SCAN ||
                it == DiagnosticStage.ACTIVITY_SCAN || it == DiagnosticStage.CONTROLLER_TRUST_SCAN
        }, executed)
        assertEquals(PrimaryAction.RESTART, runner.snapshot.value.action)
        assertTrue(runner.snapshot.value.results.values.all { it.status == DiagnosticStatus.PASS })
    }

    @Test
    fun defaultsToFixturesAndRequiresQualifiedConfirmationForLiveMode() {
        val runner = runner()
        assertEquals(DiagnosticMode.SOFTWARE_FIXTURES, runner.snapshot.value.mode)

        runner.setMode(DiagnosticMode.SUPERVISED_LIVE)
        assertEquals(DiagnosticMode.SOFTWARE_FIXTURES, runner.snapshot.value.mode)
        assertTrue(runner.snapshot.value.failureReason.orEmpty().contains("qualified-supervisor"))
        assertTrue(runner.console.value.last().detail.contains("[redacted]"))

        runner.setMode(DiagnosticMode.SUPERVISED_LIVE, qualifiedSupervisionConfirmed = true)
        assertEquals(DiagnosticMode.SUPERVISED_LIVE, runner.snapshot.value.mode)
        assertTrue(runner.snapshot.value.operation.contains("SUPERVISED_LIVE"))
        assertTrue(runner.console.value.last().detail.contains("SUPERVISED_LIVE"))
    }

    @Test
    fun retryKeepsSuccessfulResultsAndOnlyRetriesBlockedStages() {
        var flakyRuns = 0
        val probes = mapOf(
            DiagnosticStage.APP_PERMISSIONS to StageProbe { _, _, _, _ ->
                flakyRuns++
                if (flakyRuns == 1) ProbeResult(DiagnosticStatus.BLOCKED, "Wi-Fi unavailable")
                else ProbeResult(DiagnosticStatus.PASS, "Permissions okay")
            },
        )
        val runner = runner(probes)
        runner.start()
        runner.submitQr(ScannedQr(QrScanKind.CONTROL, "valid-control"))
        runner.submitQr(ScannedQr(QrScanKind.SESSION, "valid-session"))
        runner.submitQr(ScannedQr(QrScanKind.ACTIVITY, "valid-activity"))
        assertEquals(DiagnosticStatus.BLOCKED, runner.snapshot.value.results[DiagnosticStage.APP_PERMISSIONS]?.status)
        val successfulControlScan = runner.snapshot.value.results[DiagnosticStage.CONTROL_SCAN]
        assertEquals(DiagnosticStatus.PASS, successfulControlScan?.status)
        assertEquals(PrimaryAction.RETRY_FAILED, runner.snapshot.value.action)

        runner.retryFailed()
        assertEquals(2, flakyRuns)
        assertEquals(DiagnosticStatus.PASS, runner.snapshot.value.results[DiagnosticStage.APP_PERMISSIONS]?.status)
        assertEquals(successfulControlScan, runner.snapshot.value.results[DiagnosticStage.CONTROL_SCAN])
        assertEquals(DiagnosticStatus.BLOCKED, runner.snapshot.value.results[DiagnosticStage.WIFI]?.status)
        // Missing integrations remain explicitly blocked, never represented as network success.
        assertEquals(DiagnosticStatus.BLOCKED, runner.snapshot.value.results[DiagnosticStage.REACHABILITY]?.status)
    }

    @Test
    fun liveRetryRechecksPreviousWifiAndTrustPassesAfterControllerConnectionFails() {
        val checked = mutableListOf<DiagnosticStage>()
        val networkStages = listOf(
            DiagnosticStage.WIFI,
            DiagnosticStage.REACHABILITY,
            DiagnosticStage.HTTPS_TRUST,
            DiagnosticStage.RETRY_RECOVERY,
        )
        val probes = networkStages.associateWith {
            StageProbe { _, stage, _, _ ->
                checked += stage
                val dropped = stage == DiagnosticStage.RETRY_RECOVERY && checked.count { it == stage } == 1
                if (dropped) ProbeResult(DiagnosticStatus.BLOCKED, "Controller Wi-Fi lost")
                else ProbeResult(DiagnosticStatus.PASS, "Check passed")
            }
        }
        val runner = runner(probes)
        runner.setMode(DiagnosticMode.SUPERVISED_LIVE, qualifiedSupervisionConfirmed = true)
        runner.start()
        runner.submitQr(ScannedQr(QrScanKind.CONTROL, "valid-control"))
        runner.submitQr(ScannedQr(QrScanKind.TRUST, "valid-trust"))
        runner.submitQr(ScannedQr(QrScanKind.SESSION, "valid-session"))
        runner.submitQr(ScannedQr(QrScanKind.ACTIVITY, "valid-activity"))
        assertEquals(PrimaryAction.RETRY_FAILED, runner.snapshot.value.action)
        assertEquals(networkStages, checked)

        runner.retryFailed()

        assertEquals(networkStages + networkStages, checked)
        assertEquals(DiagnosticStatus.PASS, runner.snapshot.value.results[DiagnosticStage.RETRY_RECOVERY]?.status)
        assertEquals(null, runner.snapshot.value.activeQrKind)
    }

    @Test
    fun cancellationStopsQrWaitAndDoesNotExposePayloadInConsole() {
        val runner = runner()
        runner.start()
        runner.submitQr(ScannedQr(QrScanKind.CONTROL, "valid-private-payload"))
        runner.cancel()
        assertEquals(PrimaryAction.RESTART, runner.snapshot.value.action)
        assertFalse(runner.console.value.joinToString().contains("valid-private-payload"))
    }

    @Test
    fun reportAndConsoleAreSanitizedAndUseMillisecondUtcTimestamps() {
        var now = 1_700_000_000_123L
        val runner = DefaultDiagnosticRunner(
            ContextWrapper(null),
            object : DiagnosticIntegration {
                override fun isValidQr(kind: QrScanKind, rawPayload: String) = true
                override val probes = mapOf(
                    DiagnosticStage.APP_PERMISSIONS to StageProbe { _, _, _, _ ->
                        ProbeResult(
                            DiagnosticStatus.PASS,
                            "token=secret123; student Alice; sntch://pair/v2/demo/0123456789abcdef?pin=SNTCH928",
                        )
                    },
                )
            },
            Dispatchers.Unconfined,
            clock = { now++ },
        )
        runner.start()
        val report = DiagnosticReport.export(runner.snapshot.value, runner.console.value)
        assertFalse(report.contains("secret123"))
        assertFalse(report.contains("0123456789abcdef"))
        assertFalse(report.contains("SNTCH928"))
        assertFalse(report.contains("valid-private"))
        assertTrue(report.contains("token=[redacted]"))
        assertTrue(runner.console.value.first().timestamp.matches(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z""")))
        assertNotNull(runner.snapshot.value.results[DiagnosticStage.APP_PERMISSIONS]?.durationMs)
    }
}
