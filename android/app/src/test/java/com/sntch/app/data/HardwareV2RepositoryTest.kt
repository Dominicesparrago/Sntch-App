package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Workflow-level contract tests for the HTTPS v2 repository. The fake transport
 * reproduces the response shapes in firmware/lib/sntch_core (packages.cpp,
 * admission.cpp, hardware.cpp) so resume, commit and checksum handling can be
 * verified without hardware or TLS.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HardwareV2RepositoryTest {

    private lateinit var prefs: AppPrefs
    private lateinit var transport: FakeTransport
    private lateinit var repo: HardwareV2Repository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = AppPrefs(context, InMemorySecretStore())
        transport = FakeTransport()
        repo = HardwareV2Repository(
            prefs = prefs,
            apiFor = { transport },
            installationId = { "0123456789abcdef0123456789abcdef" },
            installationKey = { "a".repeat(64) },
        )
        prefs.v2TeacherToken = "b".repeat(64)
        prefs.v2StudentBearer = "c".repeat(64)
    }

    private class InMemorySecretStore : SecretStore {
        private val values = mutableMapOf<String, String>()

        override fun get(name: String): String? = values[name]

        override fun put(name: String, secret: String) {
            values[name] = secret
        }

        override fun remove(name: String) {
            values.remove(name)
        }

        override fun getOrCreateHex(name: String, byteCount: Int): String =
            values.getOrPut(name) { "0".repeat(byteCount * 2) }
    }

    @Test
    fun pairPersistsTheAcceptedTokenAndUsesFirmwareSafeProfileIds() = runBlocking {
        val result = repo.pairTeacher("local-profile-uuid", "246810", "a".repeat(16))

        assertEquals("e".repeat(64), result.token)
        assertEquals("e".repeat(64), prefs.v2TeacherToken)
        assertEquals(32, transport.lastPairProfileId.length)
        assertTrue(transport.lastPairProfileId.matches(Regex("[A-Za-z0-9_-]{1,32}")))
        assertEquals("0123456789abcdef0123456789abcdef", transport.lastPairInstallationId)
        assertEquals("a".repeat(64), transport.lastPairInstallationKey)
    }

    @Test
    fun pairingOnlyControllerVerifiesTeacherSessionThroughState() = runBlocking {
        transport.pairingOnly = true
        val connection = repo.teacherConnection()
        assertTrue(connection.pairingOnly)
        assertEquals(prefs.v2TeacherToken, transport.lastStateToken)
    }

    @Test
    fun teacherDiagnosticsRemainAvailableButClassroomActionsFailClosedWhenStorageIsUnavailable() = runBlocking {
        transport.storageHealthy = false

        val connection = repo.teacherConnection()
        assertEquals(false, connection.storageHealthy)
        assertEquals(prefs.v2TeacherToken, transport.lastStateToken)

        val failure = runCatching { repo.classroomState() }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message?.contains("storage is unavailable", ignoreCase = true) == true)
    }

    @Test
    fun pairingAndSignOutRemainAvailableWhenStorageIsUnavailable() = runBlocking {
        transport.storageHealthy = false

        repo.pairTeacher("local-profile-uuid", "246810", "a".repeat(16))
        repo.signOutTeacher()

        assertEquals("", prefs.v2TeacherToken)
    }

    @Test
    fun studentAdmissionFailsClosedWhenStorageHealthIsUnknown() = runBlocking {
        transport.storageHealthy = null

        val failure = runCatching { repo.studentAdmission() }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message?.contains("health is unknown", ignoreCase = true) == true)
    }

    @Test
    fun studentPackageOperationsFailClosedWhenStorageIsUnavailable() = runBlocking {
        transport.storageHealthy = false

        val failure = runCatching {
            repo.uploadSubmission("sub-1", "{\"answers\":{}}".toByteArray(), "run-9")
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message?.contains("storage is unavailable", ignoreCase = true) == true)
        assertEquals(null, transport.lastManifest)
    }

    @Test
    fun classroomStateCarriesMembersReviewsAndSlotCounts() = runBlocking {
        val state = repo.classroomState()

        assertEquals("cls-1", state.activeId)
        assertEquals("SNT-7K29A", state.activeCode)
        assertTrue(state.enrollmentOpen)
        assertEquals(15, state.participants)
        assertEquals(1, state.activeSlots)
        assertEquals(1, state.waiting)
        assertEquals(1, state.pending)
        assertEquals("Ana Cruz", state.classrooms.single().name)
        assertEquals("001", state.reviews.single().studentNumber)
        assertEquals("changed-device", state.reviews.single().reason)
        assertTrue(state.members.single().revoked)
    }

    @Test
    fun activityUploadResumesAtTheControllerNextChunkAndCommitsUntilPersisted() = runBlocking {
        val bytes = ByteArray(5_000) { (it % 251).toByte() }
        transport.resumeAtChunk = 1
        transport.verifyingCommits = 1

        val receipt = repo.uploadActivity("activity-1", bytes)

        assertEquals("persisted", receipt.state)
        assertEquals(listOf(1, 2), transport.uploadedChunkIndexes)
        assertEquals(2, transport.commitCalls)
        assertEquals(HardwareV2Repository.crc32Hex(bytes), receipt.crc32)
        assertEquals("student", transport.lastManifest?.getString("audience"))
        assertEquals(5_000, transport.lastManifest!!.getInt("bytes"))
        assertEquals(1, transport.lastManifest!!.getInt("version"))
    }

    @Test
    fun imageActivityPayloadFitsTheFirmwareOpaquePackageContract() = runBlocking {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        val bytes = ActivityPackage(
            activityId = "activity-image",
            title = "Diagram",
            instructions = "",
            kind = "activity",
            durationMin = 5,
            rulesVersion = 1,
            questions = listOf(
                PackagedQuestion(
                    id = 1,
                    type = "text",
                    prompt = "Describe this.",
                    image = PackagedImage(
                        mimeType = "image/png",
                        altText = "A diagram",
                        base64 = java.util.Base64.getEncoder().encodeToString(png),
                    ),
                ),
            ),
        ).encode()

        val receipt = repo.uploadActivity("activity-image", bytes)

        assertEquals(bytes.size, transport.lastManifest?.getInt("bytes"))
        assertEquals(bytes.size, receipt.bytes)
        assertEquals(HardwareV2Repository.crc32Hex(bytes), receipt.crc32)
        assertTrue(ActivityPackage.decode(bytes).questions.single().image != null)
    }

    @Test
    fun archivedSubmissionBytesAreVerifiedAndDeliveryThenAckAreAvailable() = runBlocking {
        val bytes = ByteArray(2_500) { (it % 127).toByte() }
        transport.archivedSubmission = bytes

        val runs = repo.listArchivedRuns()
        val submissions = repo.listArchivedSubmissions("cls-1", "run-archived")
        val (downloaded, crc) = repo.downloadArchivedSubmission("cls-1", "run-archived", "sub-archived")
        repo.reconcileArchivedSubmission("cls-1", "run-archived", "sub-archived", crc, acknowledge = false)
        repo.reconcileArchivedSubmission("cls-1", "run-archived", "sub-archived", crc, acknowledge = true)

        assertEquals("run-archived", runs.single().runId)
        assertEquals("sub-archived", submissions.single().id)
        assertTrue(bytes.contentEquals(downloaded))
        assertEquals(HardwareV2Repository.crc32Hex(bytes), crc)
        assertEquals(listOf("delivery", "ack"), transport.archiveActions)
    }

    @Test
    fun submissionUploadDeclaresTheRunAndUsesTheStudentBearer() = runBlocking {
        val bytes = "{\"answers\":{}}".toByteArray()

        val receipt = repo.uploadSubmission("sub-1", bytes, "run-9")

        assertEquals("persisted", receipt.state)
        assertEquals("run-9", transport.lastManifest?.getString("runId"))
        assertEquals("c".repeat(64), transport.lastPackageBearer)
        assertEquals(listOf(0), transport.uploadedChunkIndexes)
    }

    @Test(expected = IllegalStateException::class)
    fun uploadRejectsAControllerChecksumMismatch() {
        runBlocking {
            transport.corruptReceiptCrc = true
            repo.uploadActivity("activity-1", ByteArray(10) { 1 })
        }
    }

    @Test
    fun downloadVerifiesEveryChunkAgainstTheDeclaredCrc() = runBlocking {
        val bytes = ByteArray(4_100) { (it % 97).toByte() }
        transport.downloadPackage = bytes
        val (downloaded, crc) = repo.downloadActivity("activity-1")

        assertTrue(bytes.contentEquals(downloaded))
        assertEquals(HardwareV2Repository.crc32Hex(bytes), crc)
        assertEquals(listOf(0, 1, 2), transport.downloadedChunkIndexes)
    }

    @Test
    fun joinStoresTheGrantAsTheAdmissionBearer() = runBlocking {
        val state = repo.join("local-profile-uuid", "cls-1", "d".repeat(64))

        assertEquals("authorized", state.admission)
        assertEquals("active", state.queueState)
        assertEquals("d".repeat(64), prefs.v2StudentBearer)
        assertEquals("cls-1", prefs.v2StudentClassroomId)
        assertEquals(32, transport.lastJoinProfileId.length)
    }

    @Test
    fun transientAdmissionDisconnectDoesNotCancelThePersistedQueueRequest() = runBlocking {
        transport.queueState = "waiting"
        transport.admissionFailure = IllegalStateException("transient connection loss")

        val firstFailure = runCatching {
            repo.awaitTransferLease("download", timeoutMs = 5_000)
        }.exceptionOrNull()
        assertTrue(firstFailure is IllegalStateException)
        assertEquals(0, transport.cancelCalls)

        transport.admissionFailure = null
        transport.queueState = "active"
        val resumed = repo.awaitTransferLease("download", timeoutMs = 5_000)

        assertEquals("active", resumed.queueState)
        assertEquals(2, transport.queueCalls)
        assertEquals(0, transport.cancelCalls)
    }

    @Test
    fun creatingAClassroomRemembersTheIdentifier() = runBlocking {
        val classroom = repo.createClassroom("Grade 9 Science")

        assertEquals("Grade 9 Science", classroom.name)
        assertEquals("SNT-7K29B", classroom.code)
        assertEquals(classroom.id, prefs.v2ClassroomId)
        assertTrue(classroom.id.matches(Regex("cls-[0-9a-f]{12}")))
    }

    // ---------------------------------------------------------------- fake API

    private class FakeTransport : V2Transport {
        var resumeAtChunk = 0
        var verifyingCommits = 0
        var corruptReceiptCrc = false
        var downloadPackage: ByteArray = ByteArray(0)
        var archivedSubmission: ByteArray = ByteArray(0)
        val archiveActions = mutableListOf<String>()
        var lastManifest: JSONObject? = null
        var lastPackageBearer = ""
        var lastPairProfileId = ""
        var lastPairInstallationId = ""
        var lastPairInstallationKey = ""
        var lastStateToken = ""
        var pairingOnly = false
        var storageHealthy: Boolean? = true
        var queueState = "active"
        var admissionFailure: RuntimeException? = null
        var queueCalls = 0
        var cancelCalls = 0
        var lastJoinProfileId = ""
        var uploadedChunkIndexes = mutableListOf<Int>()
        var downloadedChunkIndexes = mutableListOf<Int>()
        var commitCalls = 0
        private var declaredCrc = ""
        private var declaredBytes = 0

        override fun capabilities() = HardwareCapabilities(
            hardwareId = "SNTCH-1",
            protocol = 2,
            recovery = "idle",
            phase = "none",
            participants = 15,
            studentSlots = 5,
            waitingSlots = 10,
            chunkBytes = 2048,
            activityMaxBytes = 524_288,
            submissionMaxBytes = 65_536,
            bleEnrollment = false,
            teacherAssociationReserved = false,
            storageHealthy = storageHealthy,
            pairingOnly = pairingOnly,
        )

        override fun pairTeacher(
            pin: String?,
            invitation: String?,
            profileId: String,
            installationId: String,
            installationKey: String,
        ): TeacherPairingResult {
            lastPairProfileId = profileId
            lastPairInstallationId = installationId
            lastPairInstallationKey = installationKey
            return TeacherPairingResult("e".repeat(64), profileId, 600_000)
        }

        override fun teacherState(token: String): JSONObject {
            lastStateToken = token
            return JSONObject().put("ok", true)
        }
        override fun logout(token: String) {}
        override fun heartbeat(token: String, teacherTimeMs: Long) = JSONObject()
        override fun recover(token: String, teacherTimeMs: Long, timeVerified: Boolean) = JSONObject()

        override fun classrooms(token: String): JSONObject = JSONObject()
            .put("ok", true)
            .put("classroomId", "cls-1")
            .put("classroomCode", "SNT-7K29A")
            .put("enrollmentOpen", true)
            .put("autoApprove", true)
            .put("participants", 15)
            .put("active", 1)
            .put("waiting", 1)
            .put("pending", 1)
            .put(
                "classrooms",
                JSONArray().put(
                    JSONObject().put("classroomId", "cls-1").put("name", "Ana Cruz")
                        .put("classroomCode", "SNT-7K29A"),
                ),
            )
            .put(
                "reviews",
                JSONArray().put(
                    JSONObject().put("profileId", "p1").put("installationId", "i1")
                        .put("studentNumber", "001").put("reason", "changed-device"),
                ),
            )
            .put(
                "members",
                JSONArray().put(
                    JSONObject().put("profileId", "p1").put("installationId", "i1")
                        .put("studentNumber", "001").put("revoked", true),
                ),
            )

        override fun createClassroom(token: String, classroomId: String, name: String) = JSONObject()
            .put("ok", true).put("classroomId", classroomId).put("classroomCode", "SNT-7K29B")

        override fun openClassroom(token: String, classroomId: String) = JSONObject().put("ok", true)
        override fun setEnrollmentPolicy(token: String, enrollmentOpen: Boolean?, autoApprove: Boolean?) =
            JSONObject().put("ok", true)

        override fun rotateClassroomCode(token: String) = JSONObject().put("ok", true)
        override fun grantStudent(
            token: String,
            profileId: String,
            installationId: String,
            studentNumber: String,
        ) = JSONObject().put("ok", true).put("grant", "f".repeat(64))

        override fun reviewStudent(token: String, profileId: String, installationId: String, approve: Boolean) =
            JSONObject().put("ok", true)

        override fun revokeStudent(token: String, profileId: String) = JSONObject().put("ok", true)

        override fun joinAdmission(
            grant: String,
            classroomId: String,
            profileId: String,
            installationId: String,
        ): JSONObject {
            lastJoinProfileId = profileId
            return JSONObject().put("ok", true).put("classroomId", classroomId)
                .put("classroomCode", "SNT-7K29A").put("admission", "authorized")
                .put("queueState", "active").put("position", 0)
        }

        override fun studentAdmission(studentBearer: String): JSONObject {
            admissionFailure?.let { throw it }
            return JSONObject().put("ok", true)
                .put("classroomId", "cls-1").put("admission", "authorized").put("queueState", queueState)
        }

        override fun queueStudentTransfer(studentBearer: String, purpose: String): JSONObject {
            queueCalls++
            return JSONObject().put("ok", true).put("admission", "authorized").put("queueState", queueState)
        }

        override fun cancelStudentTransfer(studentBearer: String): JSONObject {
            cancelCalls++
            return JSONObject().put("ok", true)
        }
        override fun configureRun(
            token: String,
            runId: String,
            activityId: String,
            startAtMs: Long,
            deadlineAtMs: Long,
            rulesVersion: Int,
        ) = JSONObject().put("ok", true).put("runId", runId).put("activityId", activityId)

        override fun runState(token: String?, studentBearer: String?) = JSONObject().put("ok", true)
        override fun markStudentReady(
            studentBearer: String,
            runId: String,
            rulesVersion: Int,
            startAtMs: Long,
            deadlineAtMs: Long,
            rulesAccepted: Boolean,
            compatible: Boolean,
        ) = JSONObject().put("ok", true).put("ready", true)

        override fun completeRun(token: String, runId: String) = JSONObject().put("ok", true)

        override fun putPackageManifest(
            token: String,
            kind: String,
            id: String,
            manifest: JSONObject,
        ): JSONObject {
            lastManifest = manifest
            lastPackageBearer = token
            declaredCrc = manifest.getString("crc32")
            declaredBytes = manifest.getInt("bytes")
            val chunks = (declaredBytes + 2047) / 2048
            return receipt(id, chunks, next = resumeAtChunk.coerceAtMost(chunks), state = "uploading")
        }

        override fun getPackageManifest(token: String, kind: String, id: String): JSONObject {
            val chunks = (downloadPackage.size + 2047) / 2048
            declaredBytes = downloadPackage.size
            declaredCrc = HardwareV2Repository.crc32Hex(downloadPackage)
            return receipt(id, chunks, next = chunks, state = "persisted")
        }

        override fun putPackageChunk(
            token: String,
            kind: String,
            id: String,
            index: Int,
            data: ByteArray,
        ): JSONObject {
            uploadedChunkIndexes += index
            val chunks = (declaredBytes + 2047) / 2048
            return receipt(id, chunks, next = index + 1, state = "uploading")
        }

        override fun getPackageChunk(token: String, kind: String, id: String, index: Int): ByteArray {
            downloadedChunkIndexes += index
            val start = index * 2048
            return downloadPackage.copyOfRange(start, minOf(start + 2048, downloadPackage.size))
        }

        override fun commitPackage(token: String, kind: String, id: String): JSONObject {
            commitCalls++
            val chunks = (declaredBytes + 2047) / 2048
            if (commitCalls <= verifyingCommits) return receipt(id, chunks, next = chunks, state = "verifying")
            val crc = if (corruptReceiptCrc) "00000000" else declaredCrc
            return receipt(id, chunks, next = chunks, state = "persisted", crc = crc)
        }

        override fun packageReceipt(token: String, kind: String, id: String) =
            receipt(id, 1, next = 1, state = "persisted")

        override fun acknowledgeActivity(token: String, id: String, crc32: String) = JSONObject().put("ok", true)
        override fun confirmSubmissionDelivery(token: String, id: String, crc32: String) =
            receipt(id, 1, next = 1, state = "delivered")

        override fun acknowledgeSubmission(token: String, id: String, crc32: String) =
            receipt(id, 1, next = 1, state = "acknowledged")

        override fun listSubmissions(token: String): JSONObject = JSONObject().put("ok", true)

        override fun listArchivedRuns(token: String): JSONObject = JSONObject().put(
            "runs",
            JSONArray().put(
                JSONObject().put("runId", "run-archived").put("classroomId", "cls-1")
                    .put("activityId", "act-archived").put("complete", true),
            ),
        )

        override fun listArchivedSubmissions(token: String, classroomId: String, runId: String): JSONObject =
            JSONObject().put(
                "submissions",
                JSONArray().put(
                    JSONObject().put("id", "sub-archived").put("participantId", "participant-1")
                        .put("bytes", archivedSubmission.size)
                        .put("crc32", HardwareV2Repository.crc32Hex(archivedSubmission))
                        .put("chunks", (archivedSubmission.size + 2047) / 2048)
                        .put("state", "persisted"),
                ),
            )

        override fun getArchivedSubmissionRecord(
            token: String,
            classroomId: String,
            runId: String,
            id: String,
            record: String,
        ): JSONObject = JSONObject()
            .put("id", id)
            .put("bytes", archivedSubmission.size)
            .put("crc32", HardwareV2Repository.crc32Hex(archivedSubmission))
            .put("chunks", (archivedSubmission.size + 2047) / 2048)
            .put("state", "persisted")

        override fun getArchivedSubmissionChunk(
            token: String,
            classroomId: String,
            runId: String,
            id: String,
            index: Int,
        ): ByteArray {
            val start = index * 2048
            return archivedSubmission.copyOfRange(start, minOf(start + 2048, archivedSubmission.size))
        }

        override fun reconcileArchivedSubmission(
            token: String,
            classroomId: String,
            runId: String,
            id: String,
            action: String,
            crc32: String,
        ): JSONObject {
            archiveActions += action
            return JSONObject().put("id", id)
                .put("state", if (action == "ack") "acknowledged" else "delivered")
        }

        private fun receipt(
            id: String,
            chunks: Int,
            next: Int,
            state: String,
            crc: String = declaredCrc,
        ) = JSONObject()
            .put("ok", true)
            .put("id", id)
            .put("version", 1)
            .put("bytes", declaredBytes)
            .put("crc32", crc)
            .put("chunkBytes", 2048)
            .put("chunks", chunks)
            .put("nextChunk", next)
            .put("verifiedChunks", if (state == "persisted") chunks else 0)
            .put("state", state)
    }
}
