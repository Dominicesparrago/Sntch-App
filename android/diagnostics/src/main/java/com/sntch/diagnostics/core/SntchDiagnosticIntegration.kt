package com.sntch.diagnostics.core

import com.sntch.app.ui.parseActivityAccessQr
import com.sntch.app.ui.parseActivityRunLocator
import com.sntch.app.ui.parseControllerTrustQr
import com.sntch.app.ui.parseHardwarePairingInvitation
import com.sntch.app.ui.parseLegacySessionQr
import com.sntch.app.ui.parseSessionAdmissionQr
import com.sntch.diagnostics.network.NetworkStageProbe
import com.sntch.diagnostics.workflow.WorkflowDiagnosticProbe

/** Wires diagnostics to the same SNTCH production parsers and HTTPS v2 transport. */
class SntchDiagnosticIntegration : DiagnosticIntegration {
    private val network = NetworkStageProbe()
    private val workflow = WorkflowDiagnosticProbe()

    override val probes: Map<DiagnosticStage, StageProbe> = buildMap {
        listOf(
            DiagnosticStage.APP_PERMISSIONS,
            DiagnosticStage.WIFI,
            DiagnosticStage.REACHABILITY,
            DiagnosticStage.HTTPS_TRUST,
            DiagnosticStage.PAIRING,
            DiagnosticStage.RETRY_RECOVERY,
        ).forEach { put(it, network) }
        listOf(
            DiagnosticStage.SESSION_ADMISSION,
            DiagnosticStage.ACTIVITY_ACCEPTANCE,
            DiagnosticStage.ACTIVITY_RETRIEVAL,
            DiagnosticStage.SUBMISSION,
        ).forEach { put(it, workflow) }
    }

    override fun isValidQr(kind: QrScanKind, rawPayload: String): Boolean = when (kind) {
        QrScanKind.CONTROL -> parseHardwarePairingInvitation(rawPayload) != null
        QrScanKind.TRUST -> parseControllerTrustQr(rawPayload) != null
        QrScanKind.SESSION ->
            parseSessionAdmissionQr(rawPayload) != null || parseLegacySessionQr(rawPayload) != null
        QrScanKind.ACTIVITY ->
            parseActivityAccessQr(rawPayload) != null || parseActivityRunLocator(rawPayload) != null
    }
}
