package com.sntch.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RegistrationDraftTest {
    @Test
    fun preservesAcademicIdsByRegistrationRole() {
        assertEquals(
            "T-100",
            ProfileRegistrationDraft(fullName = "Mira Santos", teacherId = "T-100").teacherId,
        )
        assertEquals(
            "001234",
            ProfileRegistrationDraft(fullName = "Ana Cruz", studentNumber = "001234").studentNumber,
        )
    }
}
