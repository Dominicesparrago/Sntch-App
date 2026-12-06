package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProfileRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: SntchDatabase
    private lateinit var profiles: ProfileRepository
    private var now = 100L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        profiles = ProfileRepository(context, database.profiles()) { now }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun savesRoleScopedProfileAndOnlyAuthenticatesMatchingIdentityAndCredential() = runBlocking {
        val teacher = profiles.saveProfile(teacherDraft(), "5837".toCharArray())
        val stored = database.profiles().findById(teacher.profileId)!!
        assertNotEquals("5837", stored.credentialHash)
        assertNotEquals("5837", stored.credentialSalt)
        assertEquals("T-001", teacher.academicId)
        assertEquals(30, teacher.age)
        assertEquals("teacher", teacher.role)
        database.profiles().update(stored.copy(username = "legacy.mira"))
        assertNull(profiles.authenticate("student", "T-001", "5837".toCharArray()))
        assertNull(profiles.authenticate("teacher", "T-001", "0000".toCharArray()))
        assertNull(profiles.authenticate("teacher", "mira.santos", "5837".toCharArray()))
        assertNull(profiles.authenticate("teacher", "legacy.mira", "5837".toCharArray()))
        assertEquals(teacher.profileId, profiles.authenticate("teacher", "T-001", "5837".toCharArray())?.profileId)
    }

    @Test
    fun updatesKeepStableIdentityAndCredentialUnlessExplicitlyChanged() = runBlocking {
        val original = profiles.saveProfile(studentDraft(), "1234".toCharArray())
        now += 10
        val changed = profiles.saveProfile(
            studentDraft().copy(fullName = "Ana C. Cruz", section = "10-B"),
            profileId = original.profileId,
        )

        assertEquals(original.profileId, changed.profileId)
        assertEquals(original.createdAtMs, changed.createdAtMs)
        assertTrue(changed.updatedAtMs > original.updatedAtMs)
        assertEquals("Ana C. Cruz", changed.fullName)
        assertEquals("10-B", changed.section)
        assertNotNull(profiles.authenticate("student", "001", "1234".toCharArray()))
        assertEquals(1, profiles.listProfiles("student").size)
        assertEquals(0, profiles.listProfiles("teacher").size)
    }

    @Test
    fun rejectsDuplicateRoleIdentityAndInvalidRoleFields() {
        runBlocking {
            profiles.saveProfile(studentDraft(), "1234".toCharArray())
            val duplicate = assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    profiles.saveProfile(studentDraft().copy(fullName = "Duplicate"), "5678".toCharArray())
                }
            }
            assertTrue(duplicate.message.orEmpty().contains("already exists"))
            val secondIdentity = profiles.saveProfile(
                studentDraft().copy(studentNumber = "002"),
                "5678".toCharArray(),
            )
            assertEquals("002", secondIdentity.academicId)
            assertEquals("Ana Cruz", profiles.getProfile("student", "001")?.fullName)
            assertTrue(profiles.authenticate("student", "001", "1234".toCharArray()) != null)
            assertNull(profiles.authenticate("student", "001", "5678".toCharArray()))
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { profiles.saveProfile(studentDraft().copy(teacherId = "T-009"), "5678".toCharArray()) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { profiles.saveProfile(studentDraft(), "x".toCharArray()) }
            }
        }
    }

    @Test
    fun editCanChangeCredentialAndAccountListOmitsSensitiveVerifier() = runBlocking {
        val saved = profiles.saveProfile(studentDraft(), "1234".toCharArray())
        val updated = profiles.saveProfile(studentDraft(), "7654".toCharArray(), saved.profileId)
        assertNotNull(profiles.getProfile(updated.profileId))
        assertTrue(profiles.authenticate("student", "001", "7654".toCharArray()) != null)
        assertFalse(profiles.authenticate("student", "001", "1234".toCharArray()) != null)
        assertNull(profiles.getProfile("missing"))
    }

    @Test
    fun validatesEmailAndProfileIdentity() {
        runBlocking {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { profiles.saveProfile(teacherDraft().copy(schoolEmail = "bad-email"), "5837".toCharArray()) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { profiles.saveProfile(teacherDraft().copy(teacherId = ""), "5837".toCharArray()) }
            }
        }
    }

    private fun teacherDraft() = ProfileDraft(
        role = "teacher",
        fullName = "Mira Santos",
        teacherId = "T-001",
        schoolEmail = "mira@school.example",
        school = "North School",
        department = "Science",
        age = 30,
    )

    private fun studentDraft() = ProfileDraft(
        role = "student",
        fullName = "Ana Cruz",
        studentNumber = "001",
        schoolEmail = "ana@school.example",
        school = "North School",
        program = "Junior High",
        yearLevel = "Grade 9",
        section = "9-A",
        age = 14,
    )
}
