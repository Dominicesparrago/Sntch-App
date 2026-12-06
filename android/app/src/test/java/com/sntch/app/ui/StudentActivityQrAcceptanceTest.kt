package com.sntch.app.ui

import com.sntch.app.data.ActivityAcceptanceEntity
import com.sntch.app.data.activityAcceptanceMatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudentActivityQrAcceptanceTest {
    @Test
    fun parsesOnlyStrictTypedActivityLocator() {
        val locator = parseActivityRunLocator(
            "sntch://activity/v2/hw_01/classroom-2/run_3/activity-4",
        )

        assertNotNull(locator)
        assertEquals("hw_01", locator?.hardwareId)
        assertEquals("classroom-2", locator?.classroomId)
        assertEquals("run_3", locator?.runId)
        assertEquals("activity-4", locator?.activityId)
    }

    @Test
    fun rejectsSessionControlMalformedAndDecoratedUris() {
        listOf(
            "SNTCHS|SNT12345",
            "sntch://pair/v2/hw_01/invitation",
            "sntch://activity/v2/hw/class/run",
            "sntch://activity/v2/hw/class/run/activity/extra",
            "sntch://activity/v2/hw/class/run/activity?grant=secret",
            "sntch://activity/v2/hw/class/run/activity#fragment",
            "sntch://user@activity/v2/hw/class/run/activity",
            "sntch://activity:443/v2/hw/class/run/activity",
            "sntch://activity/v2/hw%2Fother/class/run/activity",
            "sntch://activity/v2/hw/class/run/activity/",
        ).forEach { assertNull(it, parseActivityRunLocator(it)) }
    }

    @Test
    fun locatorNeverGrantsAccessWithoutExactAuthenticatedRunMatch() {
        val locator = requireNotNull(
            parseActivityRunLocator("sntch://activity/v2/hw/class/run/activity"),
        )

        assertNull(resolveAuthenticatedActivityLocator(locator, "hw", null))
        assertNull(
            resolveAuthenticatedActivityLocator(
                locator,
                trustedHardwareId = "different-hardware",
                authenticatedRun = authenticatedRun(),
            ),
        )
        assertNull(
            resolveAuthenticatedActivityLocator(
                locator.copy(runId = "other-run"),
                trustedHardwareId = "hw",
                authenticatedRun = authenticatedRun(),
            ),
        )
        assertNotNull(
            resolveAuthenticatedActivityLocator(
                locator,
                trustedHardwareId = "hw",
                authenticatedRun = authenticatedRun(),
            ),
        )
    }

    @Test
    fun persistedAcceptanceIsProfileRunStudentAndRulesVersionScoped() {
        val acceptance = ActivityAcceptanceEntity(
            profileId = "profile-1",
            studentId = "student-7",
            runId = "run-2",
            activityId = "activity-3",
            rulesVersion = 4,
            acceptedAtMs = 1234L,
        )

        assertTrue(activityAcceptanceMatches(acceptance, "profile-1", "student-7", "run-2", "activity-3", 4))
        assertFalse(activityAcceptanceMatches(acceptance, "profile-2", "student-7", "run-2", "activity-3", 4))
        assertFalse(activityAcceptanceMatches(acceptance, "profile-1", "student-8", "run-2", "activity-3", 4))
        assertFalse(activityAcceptanceMatches(acceptance, "profile-1", "student-7", "run-2", "activity-3", 5))
    }

    private fun authenticatedRun(
        complete: Boolean = false,
    ) = com.sntch.app.data.V2RunState(
        runId = "run",
        classroomId = "class",
        activityId = "activity",
        startAtMs = 1L,
        deadlineAtMs = 2L,
        rulesVersion = 4,
        complete = complete,
        ready = 0,
        phase = "scheduled",
    )
}
