package com.sntch.app.ui

import com.sntch.app.data.LocalProfile
import com.sntch.app.data.ProfileRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class AuthProfileEditDraftTest {
    @Test
    fun teacherEditDraftCarriesTeacherIdentityAndLocallyEditableDetails() {
        val profile = profile(
            role = ProfileRepository.ROLE_TEACHER,
            academicId = "T-104",
        )

        val originalDraft = profile.toDraft()
        assertEquals("T-104", originalDraft.academicId)
        val draft = originalDraft.copy(
            fullName = "Mira Santos",
            teacherId = "T-205",
            schoolEmail = "mira@new-school.example",
            school = "New School",
            department = "Mathematics",
        )

        assertEquals("T-205", draft.academicId)
        assertEquals("", draft.studentNumber)
        assertEquals("Mira Santos", draft.fullName)
        assertEquals("mira@new-school.example", draft.schoolEmail)
        assertEquals("New School", draft.school)
        assertEquals("Mathematics", draft.department)
    }

    @Test
    fun studentEditDraftCarriesStudentIdentityAndAcademicDetails() {
        val profile = profile(
            role = ProfileRepository.ROLE_STUDENT,
            academicId = "00124",
        )

        val originalDraft = profile.toDraft()
        assertEquals("00124", originalDraft.academicId)
        val draft = originalDraft.copy(
            studentNumber = "00456",
            program = "Senior High",
            yearLevel = "Grade 11",
            section = "11-B",
        )

        assertEquals("00456", draft.academicId)
        assertEquals("", draft.teacherId)
        assertEquals("Senior High", draft.program)
        assertEquals("Grade 11", draft.yearLevel)
        assertEquals("11-B", draft.section)
    }

    private fun profile(role: String, academicId: String) = LocalProfile(
        profileId = "profile-local-1",
        role = role,
        academicId = academicId,
        fullName = "Initial Name",
        schoolEmail = "initial@school.example",
        school = "Initial School",
        department = if (role == ProfileRepository.ROLE_TEACHER) "Science" else "",
        program = if (role == ProfileRepository.ROLE_STUDENT) "Junior High" else "",
        yearLevel = if (role == ProfileRepository.ROLE_STUDENT) "Grade 9" else "",
        section = if (role == ProfileRepository.ROLE_STUDENT) "9-A" else "",
        profileImagePath = null,
        createdAtMs = 100L,
        updatedAtMs = 100L,
    )
}
