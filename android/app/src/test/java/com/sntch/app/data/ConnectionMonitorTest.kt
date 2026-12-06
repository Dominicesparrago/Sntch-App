package com.sntch.app.data

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.SSLHandshakeException
import java.net.SocketTimeoutException

class ConnectionMonitorTest {

    @Test
    fun localOnlyControllerIdentityIsConnectedWithoutInternetValidation() = runBlocking {
        var probes = 0
        val monitor = ConnectionMonitor(probe = {
            probes++
            ConnectionSnapshot(controllerName = "Classroom relay", firmware = "v2", ssid = "SNTCH-EXAM")
        })

        assertTrue(monitor.probeOnce())
        assertEquals(1, probes)
        assertEquals(LinkState.Connected, monitor.status.value.state)
        assertEquals(ConnectionStage.Connected, monitor.status.value.stage)
        assertEquals("SNTCH-EXAM", monitor.status.value.ssid)
    }

    @Test
    fun authTlsAndIdentityFailuresHaveDistinctStages() = runBlocking {
        val auth = ConnectionMonitor(probe = {
            throw HardwareApiError("UNAUTHORIZED", "Rejected", 401)
        })
        assertFalse(auth.probeOnce())
        assertEquals(ConnectionStage.AuthFailed, auth.status.value.stage)

        val tls = ConnectionMonitor(probe = {
            throw SSLHandshakeException("certificate rejected")
        })
        assertFalse(tls.probeOnce())
        assertEquals(ConnectionStage.TlsFailed, tls.status.value.stage)

        val identity = ConnectionMonitor(probe = {
            throw ConnectionFailure(ConnectionStage.IdentityFailed, "Trusted identity mismatch.")
        })
        assertFalse(identity.probeOnce())
        assertEquals(ConnectionStage.IdentityFailed, identity.status.value.stage)
    }

    @Test
    fun timeoutIsInterruptedAndRetryUsesWifiConnectorContractOnlyWhenUnreachable() = runBlocking {
        var attempt = 0
        var retryCalls = 0
        val monitor = ConnectionMonitor(
            probe = {
                attempt++
                if (attempt == 1) throw SocketTimeoutException("timed out")
                ConnectionSnapshot()
            },
            retryWifi = { onStatus ->
                retryCalls++
                onStatus("Nearby Wi-Fi permission is missing or was revoked. Allow it and try again.")
            },
        )

        assertFalse(monitor.probeOnce())
        assertEquals(ConnectionStage.Interrupted, monitor.status.value.stage)
        assertTrue(monitor.retry())
        assertEquals(0, retryCalls)
        assertEquals(ConnectionStage.Connected, monitor.status.value.stage)
    }

    @Test
    fun retryRequestsWifiReconnectAfterReachabilityFailureAndSurfacesPermissionState() = runBlocking {
        var retryCalls = 0
        val monitor = ConnectionMonitor(
            probe = { throw ConnectionFailure(ConnectionStage.ReachabilityFailed, "No local route.") },
            retryWifi = { onStatus ->
                retryCalls++
                onStatus("Nearby Wi-Fi permission is missing or was revoked. Allow it and try again.")
            },
        )

        assertFalse(monitor.retry())
        assertEquals(1, retryCalls)
        assertEquals(ConnectionStage.PermissionRequired, monitor.status.value.stage)
        assertTrue(monitor.status.value.detail.contains("permission"))
    }

    @Test
    fun wifiAvailabilityImmediatelyResumesSecureProbeAfterRetry() = runBlocking {
        var attempts = 0
        val monitor = ConnectionMonitor(
            scope = this,
            stagedProbe = { report ->
                report(ControllerConnectionStage.WIFI)
                if (++attempts == 1) throw ControllerConnectionException(ControllerConnectionStage.WIFI)
                report(ControllerConnectionStage.AUTHENTICATION)
                ConnectionSnapshot(roleAuthenticated = true)
            },
            retryWifi = { onStatus -> onStatus("Connected to SNTCH-EXAM. This network is local-only.") },
        )

        assertFalse(monitor.retry())
        val connected = withTimeout(1_000) { monitor.status.first { it.roleAuthenticated } }
        assertEquals(ConnectionStage.Connected, connected.stage)
        assertEquals(ControllerConnectionStage.CONNECTED, monitor.stage.value)
        assertEquals(2, attempts)
    }

    @Test
    fun restoredWifiRepeatsTheExplicitRoleCheckOnlyOnce() = runBlocking {
        var roleChecks = 0
        val monitor = ConnectionMonitor(
            scope = this,
            stagedProbe = { ConnectionSnapshot() },
            stagedRetryProbe = {
                if (++roleChecks == 1) throw ControllerConnectionException(ControllerConnectionStage.WIFI)
                ConnectionSnapshot(roleAuthenticated = true)
            },
            retryWifi = { onStatus ->
                onStatus("Connected to SNTCH-EXAM. This network is local-only.")
                onStatus("SNTCH Wi-Fi is already connected.")
                onStatus("Controller Wi-Fi disconnected.")
            },
        )
        assertTrue(monitor.probeOnce())
        assertFalse(monitor.status.value.roleAuthenticated)
        assertEquals(0, roleChecks)

        assertFalse(monitor.retry())
        val status = withTimeout(1_000) { monitor.status.first { it.roleAuthenticated } }

        assertEquals(ConnectionStage.Connected, status.stage)
        assertEquals(2, roleChecks)
    }

    @Test
    fun retryDoesNotRequestWifiForTlsOrHttpsFailures() = runBlocking {
        for ((failedStage, statusStage) in listOf(
            ControllerConnectionStage.TLS to ConnectionStage.TlsFailed,
            ControllerConnectionStage.HTTPS to ConnectionStage.HttpsFailed,
            ControllerConnectionStage.IDENTITY to ConnectionStage.IdentityFailed,
        )) {
            val monitor = ConnectionMonitor(
                stagedProbe = { throw ControllerConnectionException(failedStage) },
                retryWifi = { error("Retry must not replace Wi-Fi for failure at $failedStage") },
            )
            assertFalse(monitor.retry())
            assertEquals(failedStage, monitor.stage.value)
            assertEquals(statusStage, monitor.status.value.stage)
        }
    }
}
