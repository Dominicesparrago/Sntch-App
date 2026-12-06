package com.sntch.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeacherPairingFeedbackTest {
    @Test
    fun deniedPairingExplainsWifiPinAndFreshQrWithoutReconnecting() {
        val feedback = teacherPairingFeedback("PAIR_DENIED", 401)

        assertTrue(feedback.orEmpty().contains("check the Wi-Fi PIN", ignoreCase = true))
        assertTrue(feedback.orEmpty().contains("fresh CONTROL QR"))
        assertTrue(feedback.orEmpty().contains("Wi-Fi connection remains connected"))
        assertTrue(feedback.orEmpty().contains("do not need to enter the Wi-Fi PIN again"))
    }

    @Test
    fun rateLimitedPairingAsksToWaitOneMinuteAndKeepWifiConnected() {
        val feedback = teacherPairingFeedback("PAIR_RATE_LIMITED", 429)

        assertTrue(feedback.orEmpty().contains("Wait one minute"))
        assertTrue(feedback.orEmpty().contains("Wi-Fi connection remains connected"))
    }

    @Test
    fun unrelatedErrorsAndMismatchedStatusesHaveNoSpecialFeedback() {
        assertNull(teacherPairingFeedback("OTHER_ERROR", 401))
        assertNull(teacherPairingFeedback("PAIR_DENIED", 500))
        assertNull(teacherPairingFeedback("PAIR_RATE_LIMITED", 401))
        assertNull(teacherPairingFeedback("OTHER_ERROR", 429))
    }
}
