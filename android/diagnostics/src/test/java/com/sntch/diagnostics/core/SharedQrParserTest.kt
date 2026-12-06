package com.sntch.diagnostics.core

import com.sntch.app.ui.parseActivityAccessQr
import com.sntch.app.ui.parseActivityRunLocator
import com.sntch.app.ui.parseHardwarePairingInvitation
import com.sntch.app.ui.parseLegacySessionQr
import com.sntch.app.ui.parseSessionAdmissionQr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedQrParserTest {
    @Test
    fun diagnosticsAcceptsTheCurrentControlQrWithAnEphemeralPin() {
        val qr = "sntch://pair/v2/controller-01/0123456789abcdef?pin=SNTCH928"
        assertTrue(SntchDiagnosticIntegration().isValidQr(QrScanKind.CONTROL, qr))
        assertEquals("controller-01", parseHardwarePairingInvitation(qr)?.hardwareId)
    }

    @Test
    fun parsesOnlyTypedControlSessionAndActivityPayloads() {
        assertEquals(
            "controller-01",
            parseHardwarePairingInvitation(
                "sntch://pair/v2/controller-01/0123456789abcdef",
            )?.hardwareId,
        )
        assertNull(parseHardwarePairingInvitation("https://example.invalid"))

        assertEquals("SNT-ABCD", parseLegacySessionQr("SNTCHS|SNT-ABCD"))
        assertEquals("class-01", parseSessionAdmissionQr("SNTCH2|class-01|${"a".repeat(64)}")?.first)
        assertNull(parseSessionAdmissionQr("SNTCHA|SNT4F7Q2"))

        assertEquals("SNT4F7Q2", parseActivityAccessQr("SNTCHA|SNT4F7Q2"))
        assertEquals(
            "run-01",
            parseActivityRunLocator(
                "sntch://activity/v2/controller-01/class-01/run-01/activity-01",
            )?.runId,
        )
        assertNull(parseActivityAccessQr("SNTCHS|SNT4F7Q2"))
    }
}
