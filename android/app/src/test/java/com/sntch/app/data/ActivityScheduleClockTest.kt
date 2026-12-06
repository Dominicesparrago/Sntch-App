package com.sntch.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ActivityScheduleClockTest {
    @Test
    fun monotonicElapsedTimeIgnoresWallClockJumps() {
        val scheduleNow = activityScheduleNow(
            wallAnchorMs = 1_000_000L,
            elapsedAnchorMs = 50_000L,
            elapsedNowMs = 65_000L,
            wallNowMs = 9_000_000L,
        )

        assertEquals(1_015_000L, scheduleNow)
    }

    @Test
    fun rebootInvalidatesTheSameBootAnchor() {
        assertThrows(IllegalArgumentException::class.java) {
            activityScheduleNow(
                wallAnchorMs = 1_000_000L,
                elapsedAnchorMs = 50_000L,
                elapsedNowMs = 5_000L,
                wallNowMs = 1_100_000L,
            )
        }
    }

    @Test
    fun packagesWithoutClockAnchorsFailClosedInsteadOfUsingWallTime() {
        assertThrows(IllegalStateException::class.java) {
            activityScheduleNow(null, null, elapsedNowMs = 90L, wallNowMs = 1_234L)
        }
    }
}
