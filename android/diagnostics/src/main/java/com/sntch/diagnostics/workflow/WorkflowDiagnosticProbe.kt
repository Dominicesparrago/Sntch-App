package com.sntch.diagnostics.workflow

import android.content.Context
import com.sntch.app.ui.parseActivityAccessQr
import com.sntch.app.ui.parseActivityRunLocator
import com.sntch.app.ui.parseLegacySessionQr
import com.sntch.app.ui.parseSessionAdmissionQr
import com.sntch.diagnostics.core.DiagnosticMode
import com.sntch.diagnostics.core.DiagnosticStage
import com.sntch.diagnostics.core.DiagnosticStatus
import com.sntch.diagnostics.core.ProbeContext
import com.sntch.diagnostics.core.ProbeResult
import com.sntch.diagnostics.core.StageProbe

/**
 * Safe workflow probes for the actual SNTCH QR formats.
 *
 * This class deliberately does not join a classroom, accept rules, download an
 * activity, submit answers, or retry a transfer. Those operations mutate
 * admission/activity state (and submission creates an academic record). A
 * supervised, read-only repository adapter can be added by the workflow owner;
 * until then the downstream stages remain explicitly unavailable.
 */
class WorkflowDiagnosticProbe : StageProbe {
    override suspend fun execute(
        context: Context,
        stage: DiagnosticStage,
        inputs: ProbeContext,
        log: (com.sntch.diagnostics.core.ConsoleEntry) -> Unit,
    ): ProbeResult = when (stage) {
        DiagnosticStage.SESSION_SCAN -> inspectSessionQr(inputs)
        DiagnosticStage.SESSION_ADMISSION -> unavailableAfterQr(
            qrPresent = inputs.sessionQr != null,
            summary = "Admission verification needs a supervised, read-only controller check.",
        )
        DiagnosticStage.ACTIVITY_SCAN -> inspectActivityQr(inputs)
        DiagnosticStage.ACTIVITY_ACCEPTANCE -> unavailableAfterQr(
            qrPresent = inputs.activityQr != null,
            summary = "Acceptance is profile- and run-specific; this probe will not record acceptance.",
        )
        DiagnosticStage.ACTIVITY_RETRIEVAL -> ProbeResult(
            DiagnosticStatus.SKIPPED,
            "Retrieval needs an isolated package fixture or supervised repository evidence.",
        )
        DiagnosticStage.SUBMISSION -> ProbeResult(
            DiagnosticStatus.SKIPPED,
            "Submission is not performed by diagnostics because it could create an academic record.",
        )
        else -> ProbeResult(
            DiagnosticStatus.SKIPPED,
            "This workflow probe does not own the ${stage.title} check.",
        )
    }

    private fun inspectSessionQr(inputs: ProbeContext): ProbeResult {
        val raw = inputs.sessionQr
            ?: return ProbeResult(DiagnosticStatus.BLOCKED, "Scan a SESSION QR before checking its format.")

        // The current v2 admission QR carries a classroom ID and an installation
        // grant. Legacy typed session codes are still parsed by the app as well.
        val validAdmissionGrant = parseSessionAdmissionQr(raw) != null
        val validLegacySession = parseLegacySessionQr(raw) != null
        return if (validAdmissionGrant || validLegacySession) {
            ProbeResult(
                DiagnosticStatus.PASS,
                if (inputs.mode == DiagnosticMode.SOFTWARE_FIXTURES) {
                    "SESSION QR format matches an implemented SNTCH parser; fixture only."
                } else {
                    "SESSION QR format matches an implemented SNTCH parser; admission was not changed."
                },
            )
        } else {
            ProbeResult(DiagnosticStatus.FAIL, "SESSION QR format is not recognized.")
        }
    }

    private fun inspectActivityQr(inputs: ProbeContext): ProbeResult {
        val raw = inputs.activityQr
            ?: return ProbeResult(DiagnosticStatus.BLOCKED, "Scan an ACTIVITY QR before checking its format.")

        // Accept only the two typed formats implemented by the app. A locator
        // is public routing data, not proof of membership or authorization.
        val validTypedAccessCode = parseActivityAccessQr(raw) != null
        val validRunLocator = parseActivityRunLocator(raw) != null
        return if (validTypedAccessCode || validRunLocator) {
            ProbeResult(
                DiagnosticStatus.PASS,
                if (inputs.mode == DiagnosticMode.SOFTWARE_FIXTURES) {
                    "ACTIVITY QR format matches an implemented SNTCH parser; fixture only."
                } else {
                    "ACTIVITY QR format matches an implemented SNTCH parser; run access was not verified."
                },
            )
        } else {
            ProbeResult(DiagnosticStatus.FAIL, "ACTIVITY QR format is not recognized.")
        }
    }

    private fun unavailableAfterQr(qrPresent: Boolean, summary: String): ProbeResult =
        when {
            !qrPresent -> ProbeResult(DiagnosticStatus.BLOCKED, "Scan the required QR before this check.")
            else -> ProbeResult(DiagnosticStatus.SKIPPED, summary)
        }
}
