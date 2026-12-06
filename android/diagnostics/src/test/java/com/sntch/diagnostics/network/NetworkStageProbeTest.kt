package com.sntch.diagnostics.network

import android.content.ContextWrapper
import com.sntch.app.data.ControllerConnectionException
import com.sntch.app.data.ControllerConnectionStage
import com.sntch.diagnostics.core.DiagnosticMode
import com.sntch.diagnostics.core.DiagnosticStage
import com.sntch.diagnostics.core.DiagnosticStatus
import com.sntch.diagnostics.core.ProbeContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import javax.net.ssl.SSLHandshakeException

class NetworkStageProbeTest {
    @Test
    fun fixtureModeNeverClaimsLiveWifiOrHttpsSuccess() = runBlocking {
        val probe = NetworkStageProbe()
        listOf(
            DiagnosticStage.WIFI,
            DiagnosticStage.REACHABILITY,
            DiagnosticStage.HTTPS_TRUST,
            DiagnosticStage.PAIRING,
            DiagnosticStage.RETRY_RECOVERY,
        ).forEach { stage ->
            val result = probe.execute(
                ContextWrapper(null),
                stage,
                ProbeContext(DiagnosticMode.SOFTWARE_FIXTURES),
            ) {}
            assertEquals(DiagnosticStatus.BLOCKED, result.status)
            assertFalse(result.summary.contains("verified", ignoreCase = true))
        }
    }

    @Test
    fun failuresKeepStageAndActionWithoutExposingPeerText() {
        val probe = NetworkStageProbe()
        val privateText = "fixture-private-peer-text"
        val reachability = probe.diagnoseHttpsFailure(
            ControllerConnectionException(ControllerConnectionStage.REACHABILITY, ConnectException(privateText)),
        )
        val tls = probe.diagnoseHttpsFailure(
            ControllerConnectionException(ControllerConnectionStage.TLS, SSLHandshakeException(privateText)),
        )
        val wifi = probe.diagnoseHttpsFailure(ControllerConnectionException(ControllerConnectionStage.WIFI))

        assertEquals(DiagnosticStatus.FAIL, reachability.status)
        assertTrue(reachability.summary.contains("refused"))
        assertTrue(reachability.summary.contains("retry"))
        assertEquals(DiagnosticStatus.FAIL, tls.status)
        assertTrue(tls.summary.contains("operator trust QR"))
        assertEquals(DiagnosticStatus.BLOCKED, wifi.status)
        assertTrue(wifi.summary.contains("rejoin"))
        assertFalse(listOf(reachability, tls, wifi).any { privateText in it.summary })
    }
}
