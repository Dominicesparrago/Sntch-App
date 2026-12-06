package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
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
 * The notification store is Room-backed and profile-scoped. These checks cover
 * the states the notification centre exposes without touching a controller.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationStoreTest {

    private lateinit var db: SntchDatabase
    private lateinit var dao: NotificationDao

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.notifications()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun duplicateEventsAreStoredOnce() = runBlocking {
        dao.insert(row("submission:1", "Ana submitted Photosynthesis check."))
        dao.insert(row("submission:1", "Ana submitted Photosynthesis check."))

        assertEquals(1, dao.observe("teacher:ana").first().size)
    }

    @Test
    fun unreadCountFallsWhenIndividualAndAllNotificationsAreRead() = runBlocking {
        val first = dao.insert(row("a", "Ana submitted an activity."))
        dao.insert(row("b", "Ben submitted an activity."))
        assertEquals(2, dao.observeUnread("teacher:ana").first())

        dao.markRead(first, "teacher:ana")
        assertEquals(1, dao.observeUnread("teacher:ana").first())
        assertTrue(dao.observe("teacher:ana").first().first { it.id == first }.read)

        dao.markAllRead("teacher:ana")
        assertEquals(0, dao.observeUnread("teacher:ana").first())
        assertTrue(dao.observe("teacher:ana").first().all { it.read })
    }

    @Test
    fun notificationsAreScopedToTheSignedInProfile() = runBlocking {
        dao.insert(row("a", "Ana submitted an activity."))
        dao.insert(row("a", "Ben submitted an activity.", profile = "teacher:ben"))

        assertEquals(1, dao.observe("teacher:ana").first().size)
        dao.markAllRead("teacher:ana")
        assertEquals(1, dao.observeUnread("teacher:ben").first())
    }

    @Test
    fun newestNotificationIsFirst() = runBlocking {
        dao.insert(row("old", "Old event", at = 1_000))
        dao.insert(row("new", "New event", at = 5_000))

        val rows = dao.observe("teacher:ana").first()
        assertEquals("New event", rows.first().text)
        assertFalse(rows.first().read)
    }

    private fun row(
        dedupe: String,
        text: String,
        profile: String = "teacher:ana",
        at: Long = 2_000,
    ) = NotificationEntity(
        profileKey = profile,
        text = text,
        targetType = "submission",
        targetKey = "exam:1",
        atMs = at,
        dedupeKey = "$profile:$dedupe",
    )
}
