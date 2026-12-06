package com.sntch.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionWifiLifecycleTest {
    private val state = SessionWifiLifecycle<String>()

    @Test
    fun supersededRequestCannotReplaceOrClearTheCurrentNetwork() {
        val oldRequest = Any()
        val currentRequest = Any()
        state.begin(oldRequest)
        assertTrue(state.available(oldRequest, "old-network"))

        state.begin(currentRequest)

        assertFalse(state.available(oldRequest, "late-old-network"))
        assertFalse(state.loseAndFinish(oldRequest, "old-network"))
        assertFalse(state.finish(oldRequest))
        assertTrue(state.available(currentRequest, "current-network"))
        assertEquals("current-network", state.currentNetwork())
    }

    @Test
    fun lostNetworkTerminatesRequestSoRetryMustBeginANewRequest() {
        val request = Any()
        val retryRequest = Any()
        state.begin(request)
        assertTrue(state.available(request, "controller-network"))

        assertTrue(state.loseAndFinish(request, "controller-network"))
        assertNull(state.currentNetwork())
        assertFalse(state.isActive(request))
        assertFalse(state.available(request, "same-request-reconnect"))

        state.begin(retryRequest)
        assertTrue(state.available(retryRequest, "reconnected-controller-network"))
        assertEquals("reconnected-controller-network", state.currentNetwork())
    }

    @Test
    fun staleLossCannotTerminateNewerRequestOrClearItsNetwork() {
        val oldRequest = Any()
        val currentRequest = Any()
        state.begin(oldRequest)
        assertTrue(state.available(oldRequest, "first-network"))
        state.begin(currentRequest)
        assertTrue(state.available(currentRequest, "replacement-network"))

        assertFalse(state.loseAndFinish(oldRequest, "first-network"))
        assertFalse(state.loseAndFinish(currentRequest, "first-network"))
        assertEquals("replacement-network", state.currentNetwork())
        assertTrue(state.isActive(currentRequest))
    }

    @Test
    fun finishingOrDisconnectingClearsTheRouteAndRejectsLaterCallbacks() {
        val request = Any()
        state.begin(request)
        assertTrue(state.available(request, "controller-network"))

        assertTrue(state.finish(request))
        assertNull(state.currentNetwork())
        assertFalse(state.isActive(request))
        assertFalse(state.available(request, "late-network"))

        state.begin(request)
        state.disconnect()
        assertNull(state.currentNetwork())
        assertFalse(state.isActive(request))
    }

    @Test
    fun unavailableOrDeniedRequestFinishesAndRejectsLateCallbacks() {
        val request = Any()
        state.begin(request)

        // onUnavailable (including user cancellation) and a denied request
        // both finish the active callback before reporting status.
        assertTrue(state.finish(request))
        assertFalse(state.isActive(request))
        assertFalse(state.available(request, "late-network"))
        assertNull(state.currentNetwork())
    }

    @Test
    fun permissionSelectionMatchesSpecifierApiRequirements() {
        assertNull(SessionWifiPermissionPolicy.runtimePermission(26))
        assertEquals(SessionWifiPermissionPolicy.FineLocation, SessionWifiPermissionPolicy.runtimePermission(27))
        assertEquals(SessionWifiPermissionPolicy.FineLocation, SessionWifiPermissionPolicy.runtimePermission(28))
        assertNull(SessionWifiPermissionPolicy.runtimePermission(29))
        assertNull(SessionWifiPermissionPolicy.runtimePermission(32))
        assertEquals(
            SessionWifiPermissionPolicy.NearbyWifiDevices,
            SessionWifiPermissionPolicy.runtimePermission(33),
        )
        assertEquals(
            SessionWifiPermissionPolicy.NearbyWifiDevices,
            SessionWifiPermissionPolicy.runtimePermission(36),
        )
        assertTrue(SessionWifiPermissionPolicy.usesManualWifiSettings(26))
        assertTrue(SessionWifiPermissionPolicy.usesManualWifiSettings(28))
        assertFalse(SessionWifiPermissionPolicy.usesManualWifiSettings(29))
    }
}
