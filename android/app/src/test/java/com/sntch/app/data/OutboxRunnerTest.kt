package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Exercises the durable outbox through a test-only controller transport and a
 * real (in-memory) Room database, including the states the UI exposes:
 * pending, rejected, neeeds sign-in, and confirmed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OutboxRunnerTest {

    private data class Recorded(val method: String, val path: String, val body: String, val auth: String)

    private lateinit var db: SntchDatabase
    private lateinit var prefs: AppPrefs
    private lateinit var runner: OutboxRunner
    private val requests = mutableListOf<Recorded>()
    private var override: ((String, String) -> Pair<Int, String>?)? = null

    private val date = "2026-11-16"

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()

        TestControllerTransport.install()
        val baseUrl = "http://192.168.4.1"
        TestControllerTransport.responder = { request ->
            synchronized(requests) {
                requests += Recorded(request.method, request.path, request.body, request.authorization)
            }
            override?.invoke(request.path, request.body) ?: route(request.path)
        }
        db = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = AppPrefs(context).apply {
            controllerUrl = baseUrl
            teacherToken = "teacher-token"
            studentToken = "student-token"
            studentNumber = "001"
            studentName = "Ana Cruz"
            studentId = 1
            studentSessionCode = "SNT-VDU8"
        }

        val api = ControllerApi(
            baseUrl = { baseUrl },
            connectionOpener = ControllerConnectionOpener { url ->
                url.openConnection() as java.net.HttpURLConnection
            },
        )
        runner = OutboxRunner(
            db = db,
            api = api,
            prefs = prefs,
            teacher = TeacherRepository(context, api, db, prefs),
            student = StudentRepository(context, api, db, prefs),
        )
        requests.clear()
    }

    @After
    fun tearDown() {
        TestControllerTransport.responder = null
        db.close()
    }

    // ------------------------------------------------------------------ tests

    @Test
    fun rosterUpsertPostsTheBatchThenClearsTheItem() = runBlocking {
        enqueue("roster.upsert", rosterPayload("001", "Ana Cruz", "002", "Ben Lim"))

        assertEquals(OutboxRunner.Outcome.Done, runner.runOnce())

        val post = requests.single { it.method == "POST" && it.path == "/api/teacher/students" }
        assertTrue(post.auth.endsWith("teacher-token"))
        val body = JSONObject(post.body)
        assertEquals(2, body.getJSONArray("students").length())
        assertEquals("Ana Cruz", body.getJSONArray("students").getJSONObject(0).getString("name"))
        assertEquals(0, db.outbox().pendingCount())
        // The controller snapshot replaced the cache.
        assertEquals(2, db.students().all().size)
    }

    @Test
    fun attendanceSaveConfirmsLocalMarksAndKeepsThemPendingFree() = runBlocking {
        db.attendance().upsert(
            listOf(
                AttendanceEntity("$date|9-A|1", date, "9-A", 1, "present", pendingSync = true),
            ),
        )
        enqueue(
            "attendance.save",
            JSONObject()
                .put("date", date)
                .put("section", "9-A")
                .put(
                    "marks",
                    org.json.JSONArray().put(JSONObject().put("studentId", 1).put("status", "present")),
                ),
        )

        assertEquals(OutboxRunner.Outcome.Done, runner.runOnce())

        val post = requests.single { it.method == "POST" && it.path == "/api/teacher/attendance" }
        val body = JSONObject(post.body)
        assertEquals(date, body.getString("date"))
        assertEquals("9-A", body.getString("section"))
        assertEquals(1, body.getInt("studentId"))
        assertEquals("present", body.getString("status"))

        assertTrue(db.attendance().pending().isEmpty())
        val stored = db.attendance().observe().first().single()
        assertEquals("present", stored.status)
        assertEquals(false, stored.pendingSync)
        assertEquals(0, db.outbox().pendingCount())
    }

    @Test
    fun controllerRejectionStaysVisibleWithItsReason() = runBlocking {
        override = { path, _ ->
            if (path == "/api/teacher/exams/999/publish") {
                404 to error("NOT_FOUND", "Exam 999 does not exist.")
            } else null
        }
        enqueue(
            "item.action",
            JSONObject().put("kind", "exam").put("id", 999).put("action", "publish"),
        )

        assertEquals(OutboxRunner.Outcome.Done, runner.runOnce())

        val row = db.outbox().observe().first().single()
        assertEquals("rejected", row.state)
        assertEquals("Exam 999 does not exist.", row.lastError)
        assertEquals(1, row.attempts)
    }

    @Test
    fun unknownOperationIsRejectedNotDropped() = runBlocking {
        enqueue("made.up", JSONObject())

        assertEquals(OutboxRunner.Outcome.Done, runner.runOnce())

        val row = db.outbox().observe().first().single()
        assertEquals("rejected", row.state)
        assertEquals("Unknown pending operation.", row.lastError)
    }

    @Test
    fun authFailureStopsTheRunAndAsksForSignIn() = runBlocking {
        override = { path, _ ->
            if (path == "/api/teacher/students") {
                401 to error("UNAUTHORIZED", "Sign in again.")
            } else null
        }
        enqueue("roster.upsert", rosterPayload("001", "Ana Cruz"))
        enqueue("item.action", JSONObject().put("kind", "exam").put("id", 1).put("action", "publish"))

        assertEquals(OutboxRunner.Outcome.NeedsSignIn, runner.runOnce())

        val rows = db.outbox().observe().first()
        assertEquals(2, rows.size)
        assertEquals("needsSignIn", rows.first { it.kind == "roster.upsert" }.state)
        // The second item was not attempted.
        assertEquals("pending", rows.first { it.kind == "item.action" }.state)
    }

    @Test
    fun retryableServerErrorKeepsTheItemPendingAndPropagates() {
        override = { path, _ ->
            if (path == "/api/teacher/attendance") {
                500 to error("INTERNAL", "Storage is busy.")
            } else null
        }
        runBlocking {
            enqueue(
                "attendance.all",
                JSONObject().put("date", date).put("section", "9-A").put("status", "present"),
            )
        }

        assertThrows(ApiException::class.java) {
            runBlocking { runner.runOnce() }
        }

        val row = runBlocking { db.outbox().observe().first().single() }
        assertEquals("pending", row.state)
        assertEquals("Storage is busy.", row.lastError)
    }

    @Test
    fun studentSubmitReplacesTheLocalReceiptAndClearsTheDraft() = runBlocking {
        val clientKey = "client-key-1"
        db.submissions().upsert(
            SubmissionEntity(
                key = clientKey,
                remoteId = 0,
                refType = "exam",
                refId = 1,
                sessionId = 0,
                studentId = 1,
                studentName = "Ana Cruz",
                title = "Photosynthesis check",
                status = "pending",
                score = 0,
                total = 0,
                percent = 0,
                passed = false,
                timeout = false,
                submittedMs = System.currentTimeMillis(),
                reviewed = false,
                pendingSync = true,
            ),
        )
        db.drafts().upsert(
            DraftEntity("001|exam:1|1", "001", "exam:1", 1, "0", System.currentTimeMillis()),
        )
        enqueue(
            "student.submit",
            JSONObject()
                .put("itemKey", "exam:1")
                .put("refType", "exam")
                .put("refId", 1)
                .put("clientKey", clientKey)
                .put("answers", JSONObject().put("1", 0).put("2", "oxygen"))
                .put("sessionCode", "SNT-VDU8")
                .put("studentNumber", "001"),
            clientId = clientKey,
        )

        assertEquals(OutboxRunner.Outcome.Done, runner.runOnce())

        val post = requests.single { it.path == "/api/student/submit" }
        val body = JSONObject(post.body)
        assertEquals(clientKey, body.getString("clientKey"))
        assertEquals("oxygen", body.getJSONObject("answers").getString("2"))

        val stored = db.submissions().observe().first()
        assertNull(stored.firstOrNull { it.key == clientKey })
        val confirmed = stored.first { it.key == "remote:1" }
        assertEquals("graded", confirmed.status)
        assertEquals(2, confirmed.score)
        assertEquals(2, confirmed.total)
        assertTrue(confirmed.passed)
        assertEquals(false, confirmed.pendingSync)

        assertTrue(db.drafts().forItem("001", "exam:1").isEmpty())
        assertEquals(0, db.outbox().pendingCount())
    }

    @Test
    fun integrityReportUsesStudentTokenAndDrainsFromThePersistentOutbox() = runBlocking {
        enqueue(
            "student.integrity",
            JSONObject()
                .put("examId", 7)
                .put("eventType", "app_backgrounded")
                .put("sessionCode", "SNT-VDU8")
                .put("studentNumber", "001"),
        )

        assertEquals(OutboxRunner.Outcome.Done, runner.runOnce())

        val post = requests.single { it.path == "/api/student/integrity" }
        assertEquals("Bearer student-token", post.auth)
        val body = JSONObject(post.body)
        assertEquals(7, body.getInt("examId"))
        assertEquals("app_backgrounded", body.getString("eventType"))
        assertTrue(body.getString("clientKey").isNotBlank())
        assertEquals(0, db.outbox().pendingCount())
    }

    @Test
    fun studentOutboxRenewsItsSessionAfterControllerRestart() = runBlocking {
        override = { path, _ ->
            if (path == "/api/student/integrity" && requests.count { it.path == path } == 1) {
                401 to error("TOKEN_EXPIRED", "Join again.")
            } else if (path == "/api/student/join") {
                200 to """{"ok":true,"studentToken":"renewed-token","student":{"id":1,"number":"001","name":"Ana Cruz","section":"9-A"}}"""
            } else {
                null
            }
        }
        enqueue(
            "student.integrity",
            JSONObject()
                .put("examId", 7)
                .put("eventType", "app_backgrounded")
                .put("sessionCode", "SNT-VDU8")
                .put("studentNumber", "001"),
        )

        assertEquals(OutboxRunner.Outcome.Done, runner.runOnce())

        val posts = requests.filter { it.path == "/api/student/integrity" }
        assertEquals(2, posts.size)
        assertEquals("Bearer student-token", posts[0].auth)
        assertEquals("Bearer renewed-token", posts[1].auth)
        assertEquals("renewed-token", prefs.studentToken)
        assertEquals(0, db.outbox().pendingCount())
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun enqueue(kind: String, payload: JSONObject, clientId: String = "id-${System.nanoTime()}") {
        db.outbox().insert(
            OutboxEntity(
                clientId = clientId,
                kind = kind,
                payload = payload.toString(),
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun rosterPayload(vararg pairs: String): JSONObject {
        val students = org.json.JSONArray()
        pairs.toList().chunked(2).forEach { (number, name) ->
            students.put(
                JSONObject().put("number", number).put("name", name).put("section", "9-A"),
            )
        }
        return JSONObject().put("students", students)
    }

    private fun error(code: String, message: String): String =
        JSONObject()
            .put("ok", false)
            .put("error", JSONObject().put("code", code).put("message", message))
            .toString()

    private fun route(path: String): Pair<Int, String> = when {
        path == "/api/teacher/state" -> 200 to teacherState()
        path == "/api/student/state" -> 200 to resource("student_state.json")
        path == "/api/student/submit" -> 200 to submissionResponse()
        path == "/api/teacher/students" -> 200 to """{"ok":true}"""
        path == "/api/teacher/attendance" -> 200 to """{"ok":true}"""
        else -> 200 to """{"ok":true}"""
    }

    /** The controller echoes confirmed attendance; the cache must keep it. */
    private fun teacherState(): String = JSONObject()
        .put("ok", true)
        .put(
            "students",
            org.json.JSONArray()
                .put(JSONObject().put("id", 1).put("number", "001").put("name", "Ana Cruz").put("section", "9-A"))
                .put(JSONObject().put("id", 2).put("number", "002").put("name", "Ben Lim").put("section", "9-A")),
        )
        .put("activities", org.json.JSONArray())
        .put("exams", org.json.JSONArray())
        .put("sessions", org.json.JSONArray())
        .put("submissions", org.json.JSONArray())
        .put("events", org.json.JSONArray())
        .put(
            "attendance",
            org.json.JSONArray().put(
                JSONObject()
                    .put("date", date)
                    .put("section", "9-A")
                    .put(
                        "marks",
                        org.json.JSONArray().put(JSONObject().put("studentId", 1).put("status", "present")),
                    ),
            ),
        )
        .put("settings", JSONObject().put("showCorrect", true))
        .put("device", JSONObject().put("name", "SNTCH-SIM").put("firmware", "0.1.0").put("students", 2))
        .toString()

    private fun submissionResponse(): String = JSONObject()
        .put("ok", true)
        .put(
            "submission",
            JSONObject()
                .put("id", 1)
                .put("refType", "exam")
                .put("refId", 1)
                .put("sessionId", 1)
                .put("studentId", 1)
                .put("studentName", "Ana Cruz")
                .put("title", "Photosynthesis check")
                .put("status", "graded")
                .put("score", 2)
                .put("total", 2)
                .put("percent", 100)
                .put("passed", true)
                .put("timeout", false)
                .put("submittedMs", 290),
        )
        .toString()

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("controller/$name")!!
            .bufferedReader()
            .use { it.readText() }
}
