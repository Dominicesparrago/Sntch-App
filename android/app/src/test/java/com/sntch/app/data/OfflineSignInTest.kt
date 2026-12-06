package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The offline paths must be honest: a student can only re-enter with the
 * identity the controller already issued, and a missing controller is
 * reported as offline rather than silently serving sample data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OfflineSignInTest {

    private lateinit var context: Context
    private lateinit var db: SntchDatabase
    private lateinit var prefs: AppPrefs
    private lateinit var student: StudentRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = AppPrefs(context)
        prefs.controllerUrl = "http://127.0.0.1:1"
        student = StudentRepository(context, ControllerApi { prefs.controllerUrl }, db, prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun offlineEntryRequiresTheIdentityTheControllerIssued() = runBlocking {
        assertFalse(student.canSignInOffline("001"))
        assertFalse(student.signInOffline("001"))

        prefs.studentToken = "issued-token"
        prefs.studentNumber = "001"
        prefs.studentName = "Ana Cruz"

        assertTrue(student.canSignInOffline(" 001 "))
        assertTrue(student.canSignInOffline("001"))
        assertFalse(student.canSignInOffline("002"))

        assertTrue(student.signInOffline("001"))
        assertEquals("student", prefs.role)

        assertFalse(student.signInOffline("002"))
    }

    @Test
    fun offlineEntryRefusesWhenNoTokenWasIssued() = runBlocking {
        prefs.studentNumber = "001"
        assertFalse(student.canSignInOffline("001"))
        assertFalse(student.signInOffline("001"))
        assertEquals("", prefs.role)
    }

    @Test
    fun probeReportsOfflineWithoutTouchingCachedIdentity() = runBlocking {
        prefs.studentToken = "issued-token"
        prefs.studentNumber = "001"
        val monitor = ConnectionMonitor(
            probe = { throw java.io.IOException("No controller route in this offline test.") },
        )

        assertFalse(monitor.probeOnce())
        assertEquals(LinkState.Offline, monitor.status.value.state)
        assertTrue(monitor.status.value.showBanner)
        assertEquals("issued-token", prefs.studentToken)
    }

    @Test
    fun signOutOfflineStillClearsTheDevice() = runBlocking {
        prefs.studentToken = "issued-token"
        prefs.studentNumber = "001"
        prefs.studentName = "Ana Cruz"
        prefs.studentSessionCode = "SNT-VDU8"
        prefs.role = "student"

        student.signOut()

        assertEquals("", prefs.studentToken)
        assertEquals("", prefs.studentNumber)
        assertEquals("", prefs.role)
    }
}
