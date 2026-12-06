package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProfileDatabaseIsolationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs by lazy { AppPrefs(context) }
    private val store by lazy { ProfileDatabaseStore(context) }
    private val ownerA = "profile-a"
    private val ownerB = "profile-b"

    @Before
    fun setUp() {
        context.deleteDatabase(store.databaseName(ownerA))
        context.deleteDatabase(store.databaseName(ownerB))
        prefs.studentNumber = ownerA
        prefs.activeDataProfileId = ""
    }

    @After
    fun tearDown() {
        runCatching { store.open(ownerA).close() }
        runCatching { store.open(ownerB).close() }
        context.deleteDatabase(store.databaseName(ownerA))
        context.deleteDatabase(store.databaseName(ownerB))
        prefs.activeDataProfileId = ""
        prefs.studentNumber = ""
    }

    @Test
    fun profileSwitchSeparatesQueriesAndPreservesPendingRows() = runBlocking {
        val dbA = store.open(ownerA)
        val dbB = store.open(ownerB)
        val itemKey = "local:shared-key"
        val pendingId = "same-outbox-id"
        dbA.items().upsert(listOf(item(itemKey, "Profile A activity")))
        dbA.submissions().upsert(submission("same-submission-key", "Profile A"))
        dbA.outbox().insert(outbox(pendingId, "Profile A pending submission"))
        dbA.drafts().upsert(
            DraftEntity("$ownerA|$itemKey|1", ownerA, itemKey, 1, "A's unsent answer", 1L),
        )

        prefs.activeDataProfileId = ownerA
        val api = ControllerApi { "http://127.0.0.1" }
        val repoA = TeacherRepository(context, api, dbA, prefs, ownerA)
        val studentA = StudentRepository(context, api, dbA, prefs, ownerA)
        assertEquals("Profile A activity", repoA.items().first().single().title)
        assertEquals("Profile A", repoA.submissions().first().single().studentName)
        assertEquals(pendingId, repoA.pending().first().single().clientId)
        assertEquals("A's unsent answer", studentA.drafts().first().single().value)

        prefs.activeDataProfileId = ownerB
        assertEquals(emptyList<ItemEntity>(), repoA.items().first())
        assertEquals(emptyList<SubmissionEntity>(), repoA.submissions().first())
        assertEquals(emptyList<OutboxEntity>(), repoA.pending().first())
        assertEquals(emptyList<DraftEntity>(), studentA.drafts().first())
        val rejectedStaleAction = runCatching {
            repoA.saveLocalQuestions(itemKey, listOf(NewQuestion(type = "text", prompt = "Unauthorized")))
        }.exceptionOrNull() is IllegalStateException
        assertTrue(rejectedStaleAction)

        dbB.items().upsert(listOf(item(itemKey, "Profile B activity")))
        dbB.submissions().upsert(submission("same-submission-key", "Profile B"))
        dbB.outbox().insert(outbox(pendingId, "Profile B pending submission"))
        val repoB = TeacherRepository(context, api, dbB, prefs, ownerB)
        assertEquals("Profile B activity", repoB.items().first().single().title)
        assertEquals("Profile B", repoB.submissions().first().single().studentName)

        prefs.activeDataProfileId = ownerA
        assertEquals("Profile A activity", repoA.items().first().single().title)
        assertEquals("A's unsent answer", studentA.drafts().first().single().value)
        assertEquals(pendingId, repoA.pending().first().single().clientId)
    }

    private fun item(key: String, title: String) = ItemEntity(
        key = key,
        remoteId = 0,
        kind = "activity",
        title = title,
        description = "",
        instructions = "",
        target = "",
        status = "local_only",
        durationMin = 0,
        passingPct = 0,
        questionCount = 1,
    )

    private fun submission(key: String, name: String) = SubmissionEntity(
        key = key,
        remoteId = 1,
        refType = "activity",
        refId = 1,
        sessionId = 0,
        studentId = 1,
        studentName = name,
        title = "Activity",
        status = "pending",
        score = 0,
        total = 0,
        percent = 0,
        passed = false,
        timeout = false,
        submittedMs = 1L,
        reviewed = false,
        pendingSync = true,
    )

    private fun outbox(id: String, text: String) = OutboxEntity(
        clientId = id,
        kind = "student.submit",
        payload = """{"text":"$text"}""",
        createdAt = 1L,
    )
}
