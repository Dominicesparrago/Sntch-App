package com.sntch.app.ui

import com.sntch.app.data.ConnectionMonitor
import com.sntch.app.data.ConnectionStage
import com.sntch.app.data.ControllerConnectionException
import com.sntch.app.data.ControllerConnectionStage
import com.sntch.app.data.LinkState
import com.sntch.app.design.ConnectionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionPresentationTest {
    @Test
    fun retryShowsCurrentCheckInsteadOfOldFailure() {
        val status = ConnectionMonitor.Status(stage = ConnectionStage.WifiUnavailable)
        val view = linkUi(status, controllerUrl, ControllerConnectionStage.TLS, retrying = true)

        assertEquals(ConnectionKind.Reconnecting, view.kind)
        assertEquals("Checking connection", view.title)
        assertTrue(view.detail.contains("TLS certificate"))
        assertNull(view.retryLabel)
    }

    @Test
    fun wifiAndHttpsFailuresOfferDifferentRecoveryAdvice() {
        val wifi = linkUi(ConnectionMonitor.Status(stage = ConnectionStage.WifiUnavailable), controllerUrl)
        val https = linkUi(ConnectionMonitor.Status(stage = ConnectionStage.HttpsFailed), controllerUrl)

        assertTrue(wifi.detail.contains("Approve Android"))
        assertTrue(https.detail.contains("confirm the controller address", ignoreCase = true))
        assertEquals("Retry", wifi.retryLabel)
        assertEquals("Retry", https.retryLabel)
    }

    @Test
    fun trustedControllerWithoutRoleSessionIsDistinctFromAuthenticatedConnection() {
        val status = ConnectionMonitor.Status(
            state = LinkState.Connected,
            stage = ConnectionStage.Connected,
            detail = "The controller identity is verified over HTTPS v2. No role session is signed in.",
            controllerName = "Lab controller",
        )
        val trusted = linkUi(status, controllerUrl)
        val authenticated = linkUi(
            status.copy(roleAuthenticated = true, detail = "Authenticated connection over HTTPS v2."),
            controllerUrl,
        )

        assertEquals("Controller identity verified", trusted.title)
        assertTrue(trusted.detail.contains("No role session is signed in"))
        assertEquals("Authenticated with Lab controller", authenticated.title)
        assertTrue(authenticated.detail.contains("Authenticated connection"))
        assertNull(trusted.retryLabel)
    }

    @Test
    fun rejectedCredentialsDoNotLookConnectedEvenWhenTheControllerIsReachable() {
        val status = ConnectionMonitor.Status(state = LinkState.Connected, stage = ConnectionStage.AuthFailed)
        val view = linkUi(status, controllerUrl, ControllerConnectionStage.AUTHENTICATION)

        assertEquals(ConnectionKind.Offline, view.kind)
        assertEquals("Sign-in needs attention", view.title)
        assertTrue(view.detail.contains("saved sign-in was rejected"))
        assertTrue(view.detail.contains("Retry the connection"))
        assertTrue(view.detail.contains("sign in again"))
        assertEquals("Retry", view.retryLabel)

        val studentDetail = "The saved controller sign-in was rejected. Join the classroom again."
        val student = linkUi(status.copy(detail = studentDetail), controllerUrl)
        assertEquals(ConnectionKind.Offline, student.kind)
        assertEquals(studentDetail, student.detail)
    }

    @Test
    fun directHardwareVerificationPreservesTypedFailures() {
        assertEquals(
            ConnectionStage.WifiUnavailable,
            hardwareVerificationFailure(ControllerConnectionException(ControllerConnectionStage.WIFI)),
        )
        assertEquals(
            ConnectionStage.HttpsFailed,
            hardwareVerificationFailure(ControllerConnectionException(ControllerConnectionStage.HTTPS)),
        )
        assertEquals(
            ConnectionStage.TlsFailed,
            hardwareVerificationFailure(ControllerConnectionException(ControllerConnectionStage.TLS)),
        )
        assertEquals(
            ConnectionStage.IdentityFailed,
            hardwareVerificationFailure(ControllerConnectionException(ControllerConnectionStage.IDENTITY)),
        )
    }

    private companion object {
        const val controllerUrl = "https://192.168.4.1"
    }
}
