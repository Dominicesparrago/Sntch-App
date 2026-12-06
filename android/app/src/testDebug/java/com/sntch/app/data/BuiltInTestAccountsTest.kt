package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BuiltInTestAccountsTest {
    private lateinit var context: Context
    private lateinit var database: SntchDatabase
    private lateinit var profiles: ProfileRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        profiles = ProfileRepository(context, database.profiles())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun installsOnlyTeacherAndStudentProfilesIdempotently() = runBlocking {
        coroutineScope {
            (1..8).map {
                async(Dispatchers.IO) { BuiltInTestAccounts.install(profiles) }
            }.awaitAll()
        }
        BuiltInTestAccounts.install(profiles)

        assertEquals(1, profiles.listProfiles(ProfileRepository.ROLE_TEACHER).size)
        assertEquals(1, profiles.listProfiles(ProfileRepository.ROLE_STUDENT).size)
        assertEquals(2, profiles.listProfiles().size)
        assertAuthenticated(
            ProfileRepository.ROLE_TEACHER,
            BuiltInTestAccounts.TEACHER_LOGIN,
            BuiltInTestAccounts.TEACHER_ID,
        )
        assertAuthenticated(
            ProfileRepository.ROLE_STUDENT,
            BuiltInTestAccounts.STUDENT_LOGIN,
            BuiltInTestAccounts.STUDENT_ID,
        )
        assertNull(
            profiles.authenticate(
                ProfileRepository.ROLE_TEACHER,
                BuiltInTestAccounts.TEACHER_ID,
                "wrong-password".toCharArray(),
            ),
        )
    }

    @Test
    fun mapsOnlyMatchingLoginAndRoleToAcademicIdentity() {
        assertEquals(
            BuiltInTestAccounts.TEACHER_ID,
            BuiltInTestAccounts.academicIdForLogin("teacher", "teacher.test"),
        )
        assertEquals(
            BuiltInTestAccounts.STUDENT_ID,
            BuiltInTestAccounts.academicIdForLogin("student", "student.test"),
        )
        assertNull(BuiltInTestAccounts.academicIdForLogin("student", "teacher.test"))
        assertNull(BuiltInTestAccounts.academicIdForLogin("teacher", "student.test"))
        assertNull(BuiltInTestAccounts.academicIdForLogin("admin", "admin"))
        assertNull(BuiltInTestAccounts.academicIdForLogin("teacher", "unknown"))
    }

    @Test
    fun doesNotOverwriteExistingProfileWithTestIdentity() = runBlocking {
        val profile = profiles.saveProfile(
            ProfileDraft(
                role = ProfileRepository.ROLE_TEACHER,
                fullName = "Customized Test Teacher",
                teacherId = BuiltInTestAccounts.TEACHER_ID,
                schoolEmail = "custom@example.invalid",
                school = "Custom School",
                department = "Arts",
            ),
            "CustomPass123!".toCharArray(),
        )

        BuiltInTestAccounts.install(profiles)

        assertEquals("Customized Test Teacher", profiles.getProfile(profile.profileId)?.fullName)
        assertNotNull(
            profiles.authenticate(
                ProfileRepository.ROLE_TEACHER,
                BuiltInTestAccounts.TEACHER_ID,
                "CustomPass123!".toCharArray(),
            ),
        )
        assertNull(
            profiles.authenticate(
                ProfileRepository.ROLE_TEACHER,
                BuiltInTestAccounts.TEACHER_ID,
                "1234".toCharArray(),
            ),
        )
    }

    @Test
    fun debugAdminAcceptsOnlyItsLocalCredentialAndAlwaysClearsInput() {
        assertTrue(BuiltInAdminAccount.isEnabled)

        val accepted = "sntch-admin".toCharArray()
        assertTrue(BuiltInAdminAccount.authenticate("admin", accepted))
        assertCleared(accepted)

        val wrongPassword = "not-the-password".toCharArray()
        assertFalse(BuiltInAdminAccount.authenticate("admin", wrongPassword))
        assertCleared(wrongPassword)

        val wrongUsername = "sntch-admin".toCharArray()
        assertFalse(BuiltInAdminAccount.authenticate("not-admin", wrongUsername))
        assertCleared(wrongUsername)
    }

    private suspend fun assertAuthenticated(role: String, loginName: String, expectedId: String) {
        val academicId = BuiltInTestAccounts.academicIdForLogin(role, loginName)
        assertEquals(expectedId, academicId)
        assertNotNull(profiles.authenticate(role, requireNotNull(academicId), "1234".toCharArray()))
    }

    private fun assertCleared(value: CharArray) {
        assertTrue(value.all { it == '\u0000' })
    }
}
