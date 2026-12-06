package com.sntch.diagnostics.core

import android.content.Context

/**
 * Narrow seam for wiring the app's canonical SNTCH QR parsers and diagnostics
 * probes without making this library depend on UI implementation classes.
 */
interface DiagnosticIntegration {
    fun isValidQr(kind: QrScanKind, rawPayload: String): Boolean
    val probes: Map<DiagnosticStage, StageProbe>
}

private object UnavailableDiagnosticIntegration : DiagnosticIntegration {
    override fun isValidQr(kind: QrScanKind, rawPayload: String) = false
    override val probes = emptyMap<DiagnosticStage, StageProbe>()
}

/**
 * Application integration point. Install an adapter backed by the canonical
 * SNTCH parsers before creating a runner. Unwired integrations fail closed.
 */
object DiagnosticRuntime {
    @Volatile
    private var integration: DiagnosticIntegration = UnavailableDiagnosticIntegration

    fun configure(integration: DiagnosticIntegration) {
        this.integration = integration
    }

    fun create(context: Context): DiagnosticRunner =
        DefaultDiagnosticRunner(context.applicationContext, integration)
}
