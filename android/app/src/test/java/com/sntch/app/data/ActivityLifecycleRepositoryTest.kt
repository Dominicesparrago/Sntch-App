package com.sntch.app.data

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ActivityLifecycleRepositoryTest {
    private lateinit var database: SntchDatabase
    private lateinit var repository: ActivityLifecycleRepository
    private lateinit var prefs: AppPrefs

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = AppPrefs(context, TestSecretStore())
        val hardware = HardwareV2Repository(
            prefs = prefs,
            apiFor = { error("Hardware is not used by local lifecycle tests.") },
            installationId = { "test-installation" },
            installationKey = { "0".repeat(64) },
        )
        repository = ActivityLifecycleRepository(prefs, database, hardware)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun answerEditsAreSavedLocallyAgainstSameBootElapsedTime() = runBlocking {
        val wallAnchor = System.currentTimeMillis()
        val elapsedAnchor = SystemClock.elapsedRealtime()
        database.activityPackages().upsert(packageRow(wallAnchor, elapsedAnchor))

        repository.saveAnswer("activity-1", 1, "local answer")
        repository.saveText("activity-1", "saved response")

        val saved = database.activityPackages().find("activity-1")!!
        assertEquals("""{"1":"local answer"}""", saved.answersJson)
        assertEquals("saved response", saved.text)
        assertEquals("ready", saved.state)
    }

    @Test
    fun expiredDeadlineRejectsEditsWithoutChangingSavedAnswers() = runBlocking {
        val wallAnchor = System.currentTimeMillis() - 60_000L
        val elapsedAnchor = SystemClock.elapsedRealtime()
        database.activityPackages().upsert(
            packageRow(wallAnchor, elapsedAnchor).copy(
                answersJson = """{"1":"previous"}""",
                deadlineAtMs = wallAnchor - 5_000L,
            ),
        )

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.saveAnswer("activity-1", 1, "late edit") }
        }
        assertEquals("""{"1":"previous"}""", database.activityPackages().find("activity-1")!!.answersJson)
    }

    @Test
    fun missingIncompleteInvalidAndRebootedAnchorsFailClosed() {
        assertThrows(IllegalStateException::class.java) {
            activityScheduleNow(null, null, 10_000L, 99_000L)
        }
        assertThrows(IllegalStateException::class.java) {
            activityScheduleNow(100_000L, null, 10_000L, 99_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            activityScheduleNow(-1L, 1_000L, 2_000L, 99_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            activityScheduleNow(100_000L, -1L, 2_000L, 99_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            activityScheduleNow(100_000L, 5_000L, 4_999L, 99_000L)
        }
    }

    @Test
    fun packageWithoutClockAnchorCannotSaveByFallingBackToWallTime() = runBlocking {
        database.activityPackages().upsert(
            packageRow(System.currentTimeMillis(), SystemClock.elapsedRealtime()).copy(
                scheduleAnchorWallMs = null,
                scheduleAnchorElapsedMs = null,
            ),
        )

        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.saveText("activity-1", "must remain unchanged") }
        }
        assertEquals("", database.activityPackages().find("activity-1")!!.text)
    }

    @Test
    fun receiptStateCannotRegressAndFinalizedIdentityAndBytesRemainStable() = runBlocking {
        val finalizedBytes = "immutable-submission".toByteArray()
        val finalizedPayload = android.util.Base64.encodeToString(finalizedBytes, android.util.Base64.NO_WRAP)
        database.activityPackages().upsert(
            packageRow(System.currentTimeMillis(), SystemClock.elapsedRealtime()).copy(
                state = "uploading",
                submissionId = "submission-stable",
                finalizedPayloadBase64 = finalizedPayload,
                finalizedAtMs = System.currentTimeMillis(),
            ),
        )

        database.activityPackages().advanceReceiptState("activity-1", "delivered", 10L)
        database.activityPackages().advanceReceiptState("activity-1", "hardware", 20L)
        database.activityPackages().advanceReceiptState("activity-1", "uploading", 30L)
        val delivered = database.activityPackages().find("activity-1")!!
        assertEquals("delivered", delivered.state)
        assertEquals("submission-stable", delivered.submissionId)
        assertEquals(finalizedPayload, delivered.finalizedPayloadBase64)
        assertTrue(finalizedBytes.contentEquals(android.util.Base64.decode(
            delivered.finalizedPayloadBase64,
            android.util.Base64.NO_WRAP,
        )))

        database.activityPackages().advanceReceiptState("activity-1", "confirmed", 40L)
        database.activityPackages().advanceReceiptState("activity-1", "delivered", 50L)
        assertEquals("confirmed", database.activityPackages().find("activity-1")!!.state)
    }

    @Test
    fun studentReconnectReconcilesFinalizedReceiptOnlyFromAuthenticatedServerEvidence() = runBlocking {
        val bytes = SubmissionPackage(
            submissionId = "submission-stable",
            runId = "run-1",
            activityId = "activity-1",
            studentNumber = "001",
            studentName = "Student",
            submittedAtMs = System.currentTimeMillis(),
            answers = mapOf("1" to "answer"),
            text = "",
        ).encode()
        val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        database.activityPackages().upsert(
            packageRow(System.currentTimeMillis(), SystemClock.elapsedRealtime()).copy(
                state = "hardware",
                submissionId = "submission-stable",
                finalizedPayloadBase64 = encoded,
                finalizedAtMs = System.currentTimeMillis(),
            ),
        )
        prefs.v2StudentBearer = "authenticated-student-token"
        var receiptBearer = ""
        val transport = java.lang.reflect.Proxy.newProxyInstance(
            V2Transport::class.java.classLoader,
            arrayOf(V2Transport::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "toString" -> "ReconnectReceiptTransport"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> args?.firstOrNull() === proxy
                "capabilities" -> HardwareCapabilities(
                    hardwareId = "SNTCH-1",
                    protocol = 2,
                    recovery = "idle",
                    phase = "none",
                    participants = 1,
                    studentSlots = 1,
                    waitingSlots = 0,
                    chunkBytes = 2048,
                    activityMaxBytes = 524_288,
                    submissionMaxBytes = 65_536,
                    bleEnrollment = false,
                    teacherAssociationReserved = false,
                    storageHealthy = true,
                )
                "getRelaySubmissionReceipt" -> {
                    val call = requireNotNull(args)
                    assertEquals(2, call.size)
                    receiptBearer = call[0] as String
                    assertEquals("submission-stable", call[1])
                    JSONObject()
                        .put("ok", true)
                        .put("id", "submission-stable")
                        .put("bytes", bytes.size)
                        .put("crc32", HardwareV2Repository.crc32Hex(bytes))
                        .put("state", "acknowledged")
                }
                "runState" -> {
                    val call = requireNotNull(args)
                    assertEquals(2, call.size)
                    assertTrue(call[0] == null)
                    assertEquals("authenticated-student-token", call[1])
                    JSONObject()
                        .put("ok", true)
                        .put("runId", "run-1")
                        .put("classroomId", "class-1")
                        .put("activityId", "activity-1")
                        .put("startAtMs", 1L)
                        .put("deadlineAtMs", 2L)
                        .put("rulesVersion", 1)
                }
                else -> error("Unexpected authenticated transport call: ${method.name}")
            }
        } as V2Transport
        val hardware = HardwareV2Repository(
            prefs = prefs,
            apiFor = { transport },
            installationId = { "test-installation" },
            installationKey = { "0".repeat(64) },
        )
        repository = ActivityLifecycleRepository(prefs, database, hardware)

        val run = repository.availableRun()

        assertEquals("run-1", run?.runId)
        assertEquals("authenticated-student-token", receiptBearer)
        assertEquals("confirmed", database.activityPackages().find("activity-1")!!.state)
    }

    @Test
    fun studentReconnectResumesTheSameFinalizedBytesAfterInterruptedUpload() = runBlocking {
        val bytes = SubmissionPackage(
            submissionId = "submission-stable",
            runId = "run-1",
            activityId = "activity-1",
            studentNumber = "001",
            studentName = "Student",
            submittedAtMs = System.currentTimeMillis(),
            answers = mapOf("1" to "answer"),
            text = "",
        ).encode()
        val crc = HardwareV2Repository.crc32Hex(bytes)
        database.activityPackages().upsert(
            packageRow(System.currentTimeMillis(), SystemClock.elapsedRealtime()).copy(
                state = "uploading",
                submissionId = "submission-stable",
                finalizedPayloadBase64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP),
                finalizedAtMs = System.currentTimeMillis(),
            ),
        )
        prefs.v2StudentBearer = "authenticated-student-token"
        val transferred = java.io.ByteArrayOutputStream()
        var transferBearer = ""
        var receiptBearer = ""
        val calls = mutableListOf<String>()
        val transport = java.lang.reflect.Proxy.newProxyInstance(
            V2Transport::class.java.classLoader,
            arrayOf(V2Transport::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "toString" -> "ReconnectUploadTransport"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> args?.firstOrNull() === proxy
                "capabilities" -> HardwareCapabilities(
                    hardwareId = "SNTCH-1",
                    protocol = 2,
                    recovery = "idle",
                    phase = "none",
                    participants = 1,
                    studentSlots = 1,
                    waitingSlots = 0,
                    chunkBytes = 2048,
                    activityMaxBytes = 524_288,
                    submissionMaxBytes = 65_536,
                    bleEnrollment = false,
                    teacherAssociationReserved = false,
                    storageHealthy = true,
                )
                "queueStudentTransfer" -> {
                    calls += "queue"
                    val call = requireNotNull(args)
                    assertEquals(2, call.size)
                    transferBearer = call[0] as String
                    assertEquals("upload", call[1])
                    JSONObject().put("ok", true).put("admission", "authorized").put("queueState", "active")
                }
                "putRelaySubmissionManifest" -> {
                    calls += "manifest"
                    val call = requireNotNull(args)
                    assertEquals(6, call.size)
                    assertEquals("authenticated-student-token", call[0])
                    assertEquals("submission-stable", call[1])
                    assertEquals("run-1", call[2])
                    assertEquals(1, call[3])
                    assertEquals(bytes.size, call[4])
                    assertEquals(crc, call[5])
                    JSONObject().put("ok", true).put("nextChunk", 0)
                }
                "putRelaySubmissionChunk" -> {
                    calls += "chunk"
                    val call = requireNotNull(args)
                    assertEquals(4, call.size)
                    transferBearer = call[0] as String
                    assertEquals("submission-stable", call[1])
                    assertEquals(0, call[2])
                    transferred.write(call[3] as ByteArray)
                    JSONObject().put("ok", true).put("nextChunk", 1)
                }
                "finishRelaySubmission" -> {
                    calls += "commit"
                    val call = requireNotNull(args)
                    assertEquals(2, call.size)
                    assertEquals("authenticated-student-token", call[0])
                    assertEquals("submission-stable", call[1])
                    JSONObject()
                        .put("ok", true)
                        .put("id", "submission-stable")
                        .put("bytes", bytes.size)
                        .put("crc32", crc)
                        .put("state", "received")
                }
                "getRelaySubmissionReceipt" -> {
                    calls += "receipt"
                    val call = requireNotNull(args)
                    assertEquals(2, call.size)
                    receiptBearer = call[0] as String
                    assertEquals("submission-stable", call[1])
                    JSONObject()
                        .put("ok", true)
                        .put("id", "submission-stable")
                        .put("bytes", bytes.size)
                        .put("crc32", crc)
                        .put("state", "received")
                }
                "runState" -> {
                    calls += "run-state"
                    val call = requireNotNull(args)
                    assertEquals(2, call.size)
                    assertTrue(call[0] == null)
                    assertEquals("authenticated-student-token", call[1])
                    JSONObject()
                        .put("ok", true)
                        .put("runId", "run-1")
                        .put("classroomId", "class-1")
                        .put("activityId", "activity-1")
                        .put("startAtMs", 1L)
                        .put("deadlineAtMs", 2L)
                        .put("rulesVersion", 1)
                }
                else -> error("Unexpected authenticated transport call: ${method.name}")
            }
        } as V2Transport
        repository = ActivityLifecycleRepository(
            prefs,
            database,
            HardwareV2Repository(
                prefs = prefs,
                apiFor = { transport },
                installationId = { "test-installation" },
                installationKey = { "0".repeat(64) },
            ),
        )

        val run = repository.availableRun()

        assertEquals("run-1", run?.runId)
        val savedBytes = android.util.Base64.decode(
            database.activityPackages().find("activity-1")!!.finalizedPayloadBase64,
            android.util.Base64.NO_WRAP,
        )
        assertTrue(savedBytes.contentEquals(bytes))
        assertTrue(savedBytes.contentEquals(transferred.toByteArray()))
        assertEquals("authenticated-student-token", transferBearer)
        assertEquals("authenticated-student-token", receiptBearer)
        assertEquals(listOf("queue", "manifest", "chunk", "commit", "receipt", "run-state"), calls)
        assertEquals("hardware", database.activityPackages().find("activity-1")!!.state)
        assertEquals(
            android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP),
            database.activityPackages().find("activity-1")!!.finalizedPayloadBase64,
        )
    }

    private fun packageRow(wallAnchor: Long, elapsedAnchor: Long) = ActivityPackageEntity(
        activityId = "activity-1",
        runId = "run-1",
        classroomId = "class-1",
        title = "Local work",
        instructions = "",
        kind = "activity",
        durationMin = 5,
        startAtMs = wallAnchor - 1_000L,
        deadlineAtMs = wallAnchor + 60_000L,
        rulesVersion = 1,
        crc32 = "00000000",
        payloadJson = """{"format":"sntch.activity/1","questions":[]}""",
        state = "ready",
        submissionId = "submission-1",
        answersJson = "{}",
        text = "",
        updatedAtMs = wallAnchor,
        scheduleAnchorWallMs = wallAnchor,
        scheduleAnchorElapsedMs = elapsedAnchor,
    )

    private class TestSecretStore : SecretStore {
        private val values = mutableMapOf<String, String>()

        override fun get(name: String): String? = values[name]
        override fun put(name: String, secret: String) {
            values[name] = secret
        }
        override fun remove(name: String) {
            values.remove(name)
        }
        override fun getOrCreateHex(name: String, byteCount: Int): String = "0".repeat(byteCount * 2)
    }
}
