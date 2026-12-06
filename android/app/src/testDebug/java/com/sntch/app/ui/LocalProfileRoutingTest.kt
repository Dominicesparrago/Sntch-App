package com.sntch.app.ui

import com.sntch.app.data.ProfileRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalProfileRoutingTest {
    @Test
    fun demoUsernamesResolveTheirOwnRoleRegardlessOfSelectedLoginForm() {
        assertEquals(
            LocalProfileLoginIdentity(ProfileRepository.ROLE_TEACHER, "T-DEMO-001"),
            resolveLocalProfileLoginIdentity(ProfileRepository.ROLE_STUDENT, " teacher.test "),
        )
        assertEquals(
            LocalProfileLoginIdentity(ProfileRepository.ROLE_STUDENT, "99000001"),
            resolveLocalProfileLoginIdentity(ProfileRepository.ROLE_TEACHER, "STUDENT.TEST"),
        )
    }

    @Test
    fun academicIdsStayScopedToTheSelectedRoleAndUseThatDashboard() {
        val teacher = resolveLocalProfileLoginIdentity(ProfileRepository.ROLE_TEACHER, "T-DEMO-001")
        val student = resolveLocalProfileLoginIdentity(ProfileRepository.ROLE_STUDENT, "99000001")

        assertEquals("teacher", localDashboardRoute(teacher.role))
        assertEquals("student", localDashboardRoute(student.role))
    }
}
