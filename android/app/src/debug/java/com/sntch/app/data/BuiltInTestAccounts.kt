package com.sntch.app.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Debug-only local accounts for exercising teacher and student flows.
 * They create profiles on this device only and never establish controller trust.
 */
object BuiltInTestAccounts {
    const val TEACHER_LOGIN = "teacher.test"
    const val TEACHER_ID = "T-DEMO-001"
    const val STUDENT_LOGIN = "student.test"
    const val STUDENT_ID = "99000001"
    private const val PASSWORD = "1234"
    private val installMutex = Mutex()

    fun academicIdForLogin(role: String, loginName: String): String? {
        val normalizedRole = role.trim().lowercase()
        val normalizedLogin = loginName.trim().lowercase()
        return when {
            normalizedRole == ProfileRepository.ROLE_TEACHER && normalizedLogin == TEACHER_LOGIN -> TEACHER_ID
            normalizedRole == ProfileRepository.ROLE_STUDENT && normalizedLogin == STUDENT_LOGIN -> STUDENT_ID
            else -> null
        }
    }

    suspend fun install(profiles: ProfileRepository) {
        installMutex.withLock {
            ensureProfile(
                profiles = profiles,
                role = ProfileRepository.ROLE_TEACHER,
                academicId = TEACHER_ID,
                draft = ProfileDraft(
                    role = ProfileRepository.ROLE_TEACHER,
                    fullName = "Test Teacher",
                    teacherId = TEACHER_ID,
                    schoolEmail = "test.teacher@example.invalid",
                    school = "SNTCH Demo School",
                    department = "Science",
                ),
            )
            ensureProfile(
                profiles = profiles,
                role = ProfileRepository.ROLE_STUDENT,
                academicId = STUDENT_ID,
                draft = ProfileDraft(
                    role = ProfileRepository.ROLE_STUDENT,
                    fullName = "Test Student",
                    studentNumber = STUDENT_ID,
                    schoolEmail = "test.student@example.invalid",
                    school = "SNTCH Demo School",
                    program = "Junior High",
                    yearLevel = "Grade 9",
                    section = "9-A",
                    age = 15,
                ),
            )
        }
    }

    private suspend fun ensureProfile(
        profiles: ProfileRepository,
        role: String,
        academicId: String,
        draft: ProfileDraft,
    ) {
        if (profiles.listProfiles(role).any { it.academicId == academicId }) return

        val credential = PASSWORD.toCharArray()
        try {
            profiles.saveProfile(draft, credential)
        } finally {
            credential.fill('\u0000')
        }
    }
}
