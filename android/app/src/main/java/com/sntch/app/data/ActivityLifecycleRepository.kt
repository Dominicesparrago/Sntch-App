package com.sntch.app.data

import android.util.Base64
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local materialization of the HTTPS v2 activity lifecycle.
 *
 * Academic records stay on this device: the item, its questions and answer
 * keys, the roster and the graded receipt. The controller only ever receives
 * the student-safe activity package, the immutable run schedule and the
 * opaque answer package. No academic CRUD endpoint is invented here.
 */
class ActivityLifecycleRepository(
    private val prefs: AppPrefs,
    private val db: SntchDatabase,
    private val hardware: HardwareV2Repository,
    private val ownerProfileId: String? = null,
) {
    fun runs(): Flow<List<V2RunEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.v2Runs().observe(), emptyList())
    fun packages(): Flow<List<ActivityPackageEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.activityPackages().observe(), emptyList())
    fun receipts(): Flow<List<V2SubmissionEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.v2Submissions().observe(), emptyList())

    suspend fun runForItem(itemKey: String): V2RunEntity? = withProfileOwner(ownerProfileId, prefs) {
        db.v2Runs().findForItem(itemKey)
    }

    private fun teacherTokenPresent(): Boolean = prefs.v2TeacherToken.isNotBlank()

    private fun studentJoined(): Boolean = prefs.v2StudentBearer.isNotBlank()

    fun teacherPaired(): Boolean = teacherTokenPresent()

    fun studentAdmitted(): Boolean = studentJoined()

    // ------------------------------------------------------------------ teacher

    /**
     * Serializes the student-safe package, uploads it, then establishes the
     * immutable run schedule. Repeating the same item reuses its run and
     * activity identifiers, so a retry after a dropped connection is
     * idempotent instead of creating a second package.
     */
    suspend fun distribute(
        item: ItemEntity,
        questions: List<QuestionEntity>,
        startAtMs: Long,
        deadlineAtMs: Long,
        onProgress: (String) -> Unit = {},
    ): V2RunEntity = withProfileOwner(ownerProfileId, prefs) {
        require(teacherTokenPresent()) { "Pair with the classroom hardware first." }
        val classroomId = prefs.v2ClassroomId
        require(classroomId.isNotBlank()) { "Open a classroom on the hardware screen first." }
        val now = System.currentTimeMillis()
        require(startAtMs >= now - 60_000 && startAtMs <= now + 24 * 60 * 60 * 1000L) {
            "The start time must be within the next 24 hours."
        }
        require(deadlineAtMs > startAtMs && deadlineAtMs <= startAtMs + 24 * 60 * 60 * 1000L) {
            "The deadline must be after the start and within 24 hours of it."
        }
        require(item.kind != "exam" || questions.isNotEmpty()) {
            "Add at least one question before distributing this examination."
        }
        val unsupported = distributionBlockers(questions)
        require(unsupported.isEmpty()) {
            "This firmware supports multiple-choice and short-text questions only. " +
                "Save or edit unsupported questions locally before distributing; unsupported types are never converted."
        }

        val existing = db.v2Runs().findForItem(item.key)
        if (existing == null) {
            onProgress("Reconciling archived submissions")
            collectArchivedSubmissions(onProgress)
        }
        val runId = existing?.runId ?: HardwareV2Repository.newIdentifier("run-")
        val activityId = existing?.activityId ?: HardwareV2Repository.newIdentifier("act-")
        val packageModel = ActivityPackage.from(item, questions, RULES_VERSION)
            .copy(activityId = activityId)
        val bytes = packageModel.encode()

        onProgress("Uploading activity")
        val receipt = hardware.uploadActivity(activityId, bytes)
        onProgress("Configuring the run schedule")
        val scheduledStart = existing?.startAtMs ?: startAtMs
        val scheduledDeadline = existing?.deadlineAtMs ?: deadlineAtMs
        hardware.configureRun(
            activityId = activityId,
            startAtMs = scheduledStart,
            deadlineAtMs = scheduledDeadline,
            rulesVersion = RULES_VERSION,
            runId = runId,
        )
        val row = V2RunEntity(
            runId = runId,
            classroomId = classroomId,
            activityId = activityId,
            itemKey = item.key,
            title = item.title,
            startAtMs = scheduledStart,
            deadlineAtMs = scheduledDeadline,
            rulesVersion = RULES_VERSION,
            activityCrc32 = receipt.crc32,
            activityBytes = receipt.bytes,
            state = "distributed",
            createdAtMs = existing?.createdAtMs ?: now,
        )
        db.v2Runs().upsert(row)
        prefs.v2RunId = runId
        row
    }

    suspend fun refreshRun(): V2RunState = withProfileOwner(ownerProfileId, prefs) {
        hardware.runState()
    }

    suspend fun completeRun(run: V2RunEntity): V2RunEntity = withProfileOwner(ownerProfileId, prefs) {
        hardware.completeRun(run.runId)
        db.v2Runs().setState(run.runId, "complete")
        run.copy(state = "complete")
    }

    /**
     * Fetches every persisted submission for the current run, verifies its
     * checksum against the manifest, stores a local copy, then records the
     * teacher delivery and final acknowledgements. Objective answers are scored
     * from the locally cached answer key; the hardware never sees that key.
     */
    suspend fun collectSubmissions(run: V2RunEntity, onProgress: (String) -> Unit = {}): Int =
        withProfileOwner(ownerProfileId, prefs) {
            val item = db.items().all().firstOrNull { it.key == run.itemKey }
            val questions = db.items().questions(run.itemKey)
            val listing = hardware.listSubmissions()
            var collected = 0
            listing.forEach { reference ->
                if (reference.receipt.state !in RECEIVED_STATES) return@forEach
                val previous = db.v2Submissions().find(reference.id)
                if (previous?.state == "acknowledged") return@forEach
                onProgress("Verifying ${reference.id.takeLast(6)}")
                val (bytes, crc) = hardware.downloadSubmission(reference.id)
                val parsed = SubmissionPackage.decode(bytes)
                var row = V2SubmissionEntity(
                    submissionId = reference.id,
                    runId = run.runId,
                    activityId = run.activityId,
                    participantId = reference.participantId,
                    studentNumber = parsed.studentNumber,
                    studentName = parsed.studentName,
                    crc32 = crc,
                    bytes = bytes.size,
                    payloadJson = bytes.toString(Charsets.UTF_8),
                    state = "persisted",
                    receivedAtMs = System.currentTimeMillis(),
                )
                db.v2Submissions().upsert(row)

                hardware.confirmSubmissionDelivery(reference.id, crc)
                row = row.copy(state = "delivered")
                db.v2Submissions().upsert(row)

                // Commit the complete academic record locally before the controller
                // may discard its copy after final acknowledgment.
                mergeSubmission(item, run, questions, parsed)
                hardware.acknowledgeSubmission(reference.id, crc)
                row = row.copy(state = "acknowledged")
                db.v2Submissions().upsert(row)
                collected++
            }
            collected
        }

    /**
     * Serves a bounded batch of student requests from the exact serialized
     * student-safe package cached with this local run. No hardware package
     * storage is used; retries reuse the request's transfer identifier.
     */
    suspend fun serveRelayActivityRequests(
        run: V2RunEntity,
        onProgress: (String) -> Unit = {},
    ): Int = withProfileOwner(ownerProfileId, prefs) {
        require(teacherTokenPresent()) { "Pair with the classroom hardware first." }
        val local = db.v2Runs().find(run.runId)
            ?: error("This run is not available in local Room storage.")
        require(local.activityId == run.activityId && local.itemKey == run.itemKey) {
            "The requested run does not match its local activity."
        }
        val bytes = localActivityBytes(local)
        var served = 0
        hardware.listRelayActivityRequests().forEach { request ->
            if (request.optString("runId") != run.runId ||
                request.optString("activityId") != run.activityId
            ) return@forEach
            val transferId = request.optString("transferId")
                .ifBlank { request.optString("requestId") }
                .ifBlank { request.optString("id") }
            require(transferId.isNotBlank()) { "The activity relay request has no transfer identifier." }
            onProgress("Sending activity to ${request.optString("participantId").takeLast(6)}")
            val crc = hardware.sendRelayActivity(transferId, run.activityId, run.runId, bytes)
            require(crc == local.activityCrc32) { "The local activity package changed after distribution." }
            served++
        }
        served
    }

    /** Enqueues one idempotent relay request and returns its transfer identifier. */
    suspend fun requestRelayedActivity(run: V2RunState): String = withProfileOwner(ownerProfileId, prefs) {
        require(studentJoined()) { "Join the classroom first." }
        require(run.runId.isNotBlank() && run.activityId.isNotBlank()) { "No scheduled activity is available." }
        require(hasAcceptedRules(run)) {
            "Accept this run's current rules before requesting its activity package."
        }
        hardware.awaitTransferLease("download")
        val response = hardware.requestRelayActivity(run.runId, run.activityId)
        response.optString("transferId")
            .ifBlank { response.optString("requestId") }
            .ifBlank { response.optString("id") }
            .also { require(it.isNotBlank()) { "The controller returned no activity relay identifier." } }
    }

    /**
     * Receives a volatile transfer in order, acknowledging each chunk only
     * after it has been read. The completed package is checksum-verified and
     * persisted to Room before the relay completion acknowledgment is sent.
     */
    suspend fun receiveRelayedActivity(
        run: V2RunState,
        transferId: String,
        rulesAccepted: Boolean,
        compatible: Boolean,
        onProgress: (String) -> Unit = {},
    ): ActivityPackageEntity = withProfileOwner(ownerProfileId, prefs) {
        require(studentJoined()) { "Join the classroom first." }
        require(rulesAccepted && compatible) { "Accept the rules and confirm compatibility first." }
        acceptRules(run, accepted = true)
        require(hasAcceptedRules(run)) { "Accept the current activity rules before downloading." }
        require(transferId.isNotBlank()) { "The activity relay identifier is missing." }
        db.activityPackages().find(run.activityId)
            ?.takeIf { it.runId == run.runId && it.state != "receiving" }
            ?.let { return@withProfileOwner it }
        onProgress("Waiting for the teacher to send the activity")
        var manifest: JSONObject? = null
        var lastFailure: Exception? = null
        for (attempt in 0 until RELAY_MANIFEST_POLLS) {
            try {
                manifest = hardware.relayActivityManifest(transferId)
                if ((manifest?.optInt("bytes", 0) ?: 0) > 0) break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                lastFailure = failure
            }
            if (attempt + 1 < RELAY_MANIFEST_POLLS) delay(RELAY_POLL_INTERVAL_MS)
        }
        val receivedManifest = manifest
            ?: throw (lastFailure ?: IllegalStateException("The teacher has not started the activity transfer."))
        require(receivedManifest.optInt("bytes", 0) > 0) {
            "The teacher did not start the activity transfer in time."
        }
        require(receivedManifest.optString("runId") == run.runId &&
            receivedManifest.optString("activityId") == run.activityId) {
            "The teacher sent an activity for a different run."
        }
        val size = receivedManifest.optInt("bytes")
        require(size in 1..MAX_RELAY_ACTIVITY_BYTES) { "The relayed activity size is invalid." }
        val expectedChunks = (size + HardwareV2Repository.RELAY_CHUNK_BYTES - 1) /
            HardwareV2Repository.RELAY_CHUNK_BYTES
        val chunks = receivedManifest.optInt("chunks", expectedChunks)
        require(chunks == expectedChunks && chunks in 1..MAX_RELAY_CHUNKS) {
            "The relayed activity chunk manifest is invalid."
        }
        val declaredCrc = receivedManifest.optString("crc32")
        require(declaredCrc.matches(Regex("[0-9a-f]{8}"))) { "The relayed activity checksum is invalid." }
        val output = ByteArrayOutputStream(size)
        val existing = db.activityPackages().find(run.activityId)
        if (existing?.state == "receiving") {
            require(existing.runId == run.runId && existing.crc32 == declaredCrc) {
                "The saved partial activity does not match the relay manifest."
            }
            val staged = runCatching {
                Base64.decode(existing.payloadJson, Base64.DEFAULT)
            }.getOrElse { throw IllegalStateException("The saved partial activity is corrupt.", it) }
            require(staged.size <= size) { "The saved partial activity exceeds its manifest." }
            output.write(staged)
        }
        val firstChunk = receivedManifest.optInt("nextChunk", 0)
        require(firstChunk in 0..chunks) { "The relay returned an invalid receive position." }
        require(output.size() >= minOf(size, firstChunk * HardwareV2Repository.RELAY_CHUNK_BYTES)) {
            "The relay has advanced beyond the locally saved activity."
        }
        onProgress("Receiving activity")
        for (index in firstChunk until chunks) {
            currentCoroutineContext().ensureActive()
            val chunk = hardware.relayActivityChunk(transferId, index)
            require(chunk.isNotEmpty() &&
                chunk.size == minOf(HardwareV2Repository.RELAY_CHUNK_BYTES, size - index * HardwareV2Repository.RELAY_CHUNK_BYTES)) {
                "The activity relay returned an incomplete chunk."
            }
            val offset = index * HardwareV2Repository.RELAY_CHUNK_BYTES
            val before = output.toByteArray()
            if (before.size >= offset + chunk.size) {
                require(before.copyOfRange(offset, offset + chunk.size).contentEquals(chunk)) {
                    "The relay retried a chunk that differs from locally staged data."
                }
            } else {
                require(before.size == offset) { "The local activity staging position is invalid." }
                output.write(chunk)
                val staged = output.toByteArray()
                val now = System.currentTimeMillis()
                db.activityPackages().upsert(
                    ActivityPackageEntity(
                        activityId = run.activityId,
                        runId = run.runId,
                        classroomId = run.classroomId.ifBlank { prefs.v2StudentClassroomId },
                        title = "",
                        instructions = "",
                        kind = "",
                        durationMin = 0,
                        startAtMs = run.startAtMs,
                        deadlineAtMs = run.deadlineAtMs,
                        rulesVersion = run.rulesVersion,
                        crc32 = declaredCrc,
                        payloadJson = Base64.encodeToString(staged, Base64.NO_WRAP),
                        state = "receiving",
                        submissionId = existing?.submissionId?.ifBlank { null }
                            ?: HardwareV2Repository.newIdentifier("sub-"),
                        answersJson = existing?.answersJson ?: "{}",
                        text = existing?.text.orEmpty(),
                        finalizedPayloadBase64 = existing?.finalizedPayloadBase64,
                        finalizedAtMs = existing?.finalizedAtMs,
                        updatedAtMs = now,
                        scheduleAnchorWallMs = existing?.scheduleAnchorWallMs ?: now,
                        scheduleAnchorElapsedMs = existing?.scheduleAnchorElapsedMs
                            ?: SystemClock.elapsedRealtime(),
                    ),
                )
            }
            hardware.acknowledgeRelayActivityChunk(transferId, index)
        }
        val bytes = output.toByteArray()
        require(bytes.size == size && HardwareV2Repository.crc32Hex(bytes) == declaredCrc) {
            "The relayed activity failed checksum verification."
        }
        onProgress("Verifying activity")
        val decoded = ActivityPackage.decode(bytes)
        require(decoded.activityId == run.activityId) { "The teacher sent a different activity." }
        val now = System.currentTimeMillis()
        val row = ActivityPackageEntity(
            activityId = run.activityId,
            runId = run.runId,
            classroomId = run.classroomId.ifBlank { prefs.v2StudentClassroomId },
            title = decoded.title,
            instructions = decoded.instructions,
            kind = decoded.kind,
            durationMin = decoded.durationMin,
            startAtMs = run.startAtMs,
            deadlineAtMs = run.deadlineAtMs,
            rulesVersion = run.rulesVersion,
            crc32 = declaredCrc,
            payloadJson = bytes.toString(Charsets.UTF_8),
            state = existing?.state?.takeUnless { it == "receiving" } ?: "ready",
            submissionId = existing?.submissionId?.ifBlank { null }
                ?: HardwareV2Repository.newIdentifier("sub-"),
            answersJson = existing?.answersJson ?: "{}",
            text = existing?.text.orEmpty(),
            finalizedPayloadBase64 = existing?.finalizedPayloadBase64,
            finalizedAtMs = existing?.finalizedAtMs,
            updatedAtMs = now,
            scheduleAnchorWallMs = existing?.scheduleAnchorWallMs ?: now.takeIf { existing == null },
            scheduleAnchorElapsedMs = existing?.scheduleAnchorElapsedMs
                ?: SystemClock.elapsedRealtime().takeIf { existing == null },
        )
        db.activityPackages().upsert(row)
        onProgress("Confirming activity receipt")
        hardware.completeRelayActivity(transferId, declaredCrc)
        hardware.markReady(run, rulesAccepted = true, compatible = true)
        row
    }

    /**
     * Polls one bounded relay batch, saves each verified submission in Room,
     * merges the academic receipt locally, and only then acknowledges delivery.
     */
    suspend fun collectRelaySubmissions(
        run: V2RunEntity,
        onProgress: (String) -> Unit = {},
    ): Int = withProfileOwner(ownerProfileId, prefs) {
        require(teacherTokenPresent()) { "Pair with the classroom hardware first." }
        val localRun = db.v2Runs().find(run.runId)
            ?: error("This run is not available in local Room storage.")
        require(localRun.activityId == run.activityId) { "The run does not match local activity data." }
        val item = db.items().all().firstOrNull { it.key == localRun.itemKey }
        val questions = db.items().questions(localRun.itemKey)
        var delivered = 0
        var relayListings = hardware.listRelaySubmissions()
        repeat(RELAY_MANIFEST_POLLS - 1) { attempt ->
            if (relayListings.isNotEmpty()) return@repeat
            onProgress("Waiting for student submissions")
            delay(RELAY_POLL_INTERVAL_MS)
            relayListings = hardware.listRelaySubmissions()
        }
        relayListings.forEach { listing ->
            val submissionId = listing.optString("id")
            if (submissionId.isBlank() || listing.optString("runId").let {
                    it.isNotBlank() && it != localRun.runId
                }
            ) return@forEach
            val existing = db.v2Submissions().find(submissionId)
            if (existing?.state == "delivered" || existing?.state == "acknowledged") {
                return@forEach
            }
            if (existing?.state == "persisted") {
                // The prior attempt saved the complete payload before it was
                // interrupted. Resume from Room rather than rereading chunks
                // that the volatile relay has already retired.
                val saved = existing.payloadJson.toByteArray(Charsets.UTF_8)
                require(saved.size == existing.bytes &&
                    HardwareV2Repository.crc32Hex(saved) == existing.crc32) {
                    "The locally retained submission failed integrity verification."
                }
                val parsed = SubmissionPackage.decode(saved)
                require(parsed.submissionId == submissionId && parsed.runId == localRun.runId &&
                    parsed.activityId == localRun.activityId) {
                    "The locally retained submission identity does not match its run."
                }
                mergeSubmission(item, localRun, questions, parsed)
                hardware.confirmRelaySubmissionDelivery(submissionId, existing.crc32)
                db.v2Submissions().upsert(existing.copy(state = "delivered"))
                delivered++
                return@forEach
            }
            onProgress("Receiving ${submissionId.takeLast(6)}")
            val manifest = hardware.relaySubmissionManifest(submissionId)
            require(manifest.optString("runId") == localRun.runId) {
                "The relayed submission belongs to a different run."
            }
            val activityId = manifest.optString("activityId", localRun.activityId)
            require(activityId == localRun.activityId) { "The relayed submission belongs to a different activity." }
            val size = manifest.optInt("bytes")
            require(size in 1..MAX_RELAY_SUBMISSION_BYTES) { "The relayed submission size is invalid." }
            val expectedChunks = (size + HardwareV2Repository.RELAY_CHUNK_BYTES - 1) /
                HardwareV2Repository.RELAY_CHUNK_BYTES
            val chunks = manifest.optInt("chunks", expectedChunks)
            require(chunks == expectedChunks && chunks in 1..MAX_RELAY_CHUNKS) {
                "The relayed submission chunk manifest is invalid."
            }
            val expectedCrc = manifest.optString("crc32")
            require(expectedCrc.matches(Regex("[0-9a-f]{8}"))) { "The relayed submission checksum is invalid." }
            val output = ByteArrayOutputStream(size)
            if (existing?.state == "receiving") {
                require(existing.runId == localRun.runId && existing.bytes == size &&
                    existing.crc32 == expectedCrc) {
                    "The saved partial submission does not match the relay manifest."
                }
                val staged = runCatching {
                    Base64.decode(existing.payloadJson, Base64.DEFAULT)
                }.getOrElse { throw IllegalStateException("The saved partial submission is corrupt.", it) }
                require(staged.size <= size) { "The saved partial submission exceeds its manifest." }
                output.write(staged)
            }
            val firstChunk = manifest.optInt("nextChunk", 0)
            require(firstChunk in 0..chunks) { "The relay returned an invalid receive position." }
            val savedBytes = output.toByteArray()
            require(savedBytes.size >= minOf(size, firstChunk * HardwareV2Repository.RELAY_CHUNK_BYTES)) {
                "The relay has advanced beyond the locally saved submission."
            }
            for (index in firstChunk until chunks) {
                currentCoroutineContext().ensureActive()
                val chunk = hardware.relaySubmissionChunk(submissionId, index)
                require(chunk.isNotEmpty() &&
                    chunk.size == minOf(HardwareV2Repository.RELAY_CHUNK_BYTES, size - index * HardwareV2Repository.RELAY_CHUNK_BYTES)) {
                    "The submission relay returned an incomplete chunk."
                }
                val offset = index * HardwareV2Repository.RELAY_CHUNK_BYTES
                val before = output.toByteArray()
                if (before.size >= offset + chunk.size) {
                    require(before.copyOfRange(offset, offset + chunk.size).contentEquals(chunk)) {
                        "The relay retried a chunk that differs from locally staged data."
                    }
                } else {
                    require(before.size == offset) { "The local submission staging position is invalid." }
                    output.write(chunk)
                    val staged = output.toByteArray()
                    db.v2Submissions().upsert(
                        V2SubmissionEntity(
                            submissionId = submissionId,
                            runId = localRun.runId,
                            activityId = localRun.activityId,
                            participantId = manifest.optString("participantId", listing.optString("participantId")),
                            studentNumber = "",
                            studentName = "",
                            crc32 = expectedCrc,
                            bytes = size,
                            payloadJson = Base64.encodeToString(staged, Base64.NO_WRAP),
                            state = "receiving",
                            receivedAtMs = existing?.receivedAtMs ?: System.currentTimeMillis(),
                        ),
                    )
                }
                hardware.acknowledgeRelaySubmissionChunk(submissionId, index)
            }
            val bytes = output.toByteArray()
            require(bytes.size == size && HardwareV2Repository.crc32Hex(bytes) == expectedCrc) {
                "The relayed submission failed checksum verification."
            }
            val parsed = SubmissionPackage.decode(bytes)
            require(parsed.submissionId == submissionId && parsed.runId == localRun.runId &&
                parsed.activityId == localRun.activityId) {
                "The relayed submission identity does not match its run."
            }
            val row = V2SubmissionEntity(
                submissionId = submissionId,
                runId = localRun.runId,
                activityId = localRun.activityId,
                participantId = manifest.optString("participantId", listing.optString("participantId")),
                studentNumber = parsed.studentNumber,
                studentName = parsed.studentName,
                crc32 = expectedCrc,
                bytes = bytes.size,
                payloadJson = bytes.toString(Charsets.UTF_8),
                state = "persisted",
                receivedAtMs = existing?.receivedAtMs ?: System.currentTimeMillis(),
            )
            db.v2Submissions().upsert(row)
            mergeSubmission(item, localRun, questions, parsed)
            hardware.confirmRelaySubmissionDelivery(submissionId, expectedCrc)
            db.v2Submissions().upsert(row.copy(state = "delivered"))
            delivered++
        }
        delivered
    }

    /**
     * Replays archived receipts for runs created by this installation. Unknown runs are
     * deliberately left on the controller because their local answer keys may be unavailable.
     * Each step is idempotent: retain bytes locally, mark delivery, merge locally, then ACK.
     */
    suspend fun collectArchivedSubmissions(onProgress: (String) -> Unit = {}): Int =
        withProfileOwner(ownerProfileId, prefs) {
            var collected = 0
            hardware.listArchivedRuns().forEach runLoop@{ archived ->
                val run = db.v2Runs().find(archived.runId) ?: return@runLoop
                val item = db.items().all().firstOrNull { it.key == run.itemKey }
                val questions = db.items().questions(run.itemKey)
                hardware.listArchivedSubmissions(run.classroomId, run.runId).forEach submissionLoop@{ reference ->
                    if (reference.receipt.state !in RECEIVED_STATES) return@submissionLoop
                    if (db.v2Submissions().find(reference.id)?.state == "acknowledged") return@submissionLoop
                    onProgress("Recovering ${reference.id.takeLast(6)}")
                    val (bytes, crc) = hardware.downloadArchivedSubmission(
                        run.classroomId,
                        run.runId,
                        reference.id,
                    )
                    val parsed = SubmissionPackage.decode(bytes)
                    require(parsed.submissionId == reference.id && parsed.runId == run.runId &&
                        parsed.activityId == run.activityId) {
                        "Archived submission identity does not match its run."
                    }
                    var row = V2SubmissionEntity(
                        submissionId = reference.id,
                        runId = run.runId,
                        activityId = run.activityId,
                        participantId = reference.participantId,
                        studentNumber = parsed.studentNumber,
                        studentName = parsed.studentName,
                        crc32 = crc,
                        bytes = bytes.size,
                        payloadJson = bytes.toString(Charsets.UTF_8),
                        state = "persisted",
                        receivedAtMs = System.currentTimeMillis(),
                    )
                    db.v2Submissions().upsert(row)
                    hardware.reconcileArchivedSubmission(
                        run.classroomId, run.runId, reference.id, crc, acknowledge = false,
                    )
                    row = row.copy(state = "delivered")
                    db.v2Submissions().upsert(row)
                    mergeSubmission(item, run, questions, parsed)
                    hardware.reconcileArchivedSubmission(
                        run.classroomId, run.runId, reference.id, crc, acknowledge = true,
                    )
                    db.v2Submissions().upsert(row.copy(state = "acknowledged"))
                    collected++
                }
            }
            collected
        }

    private suspend fun mergeSubmission(
        item: ItemEntity?,
        run: V2RunEntity,
        questions: List<QuestionEntity>,
        parsed: SubmissionPackage,
    ) {
        val roster = db.students().all().firstOrNull { it.number == parsed.studentNumber }
        val (score, total) = scoreObjective(questions, parsed.answers)
        val objectiveOnly = questions.isNotEmpty() && questions.all { it.type == "mc" || it.keys.trim() != "[]" }
        val passingPct = item?.passingPct ?: 0
        val percent = if (total > 0) score * 100 / total else 0
        db.submissions().upsert(
            SubmissionEntity(
                key = "v2:${parsed.submissionId}",
                remoteId = 0,
                refType = item?.kind ?: "activity",
                refId = item?.remoteId ?: 0,
                sessionId = 0,
                studentId = roster?.id ?: 0,
                studentName = parsed.studentName.ifBlank { roster?.name.orEmpty() },
                title = item?.title ?: run.title,
                status = if (objectiveOnly) "graded" else "received",
                score = score,
                total = total,
                percent = percent,
                passed = passingPct > 0 && percent >= passingPct,
                timeout = false,
                submittedMs = parsed.submittedAtMs,
                reviewed = objectiveOnly,
                answersJson = JSONObject().apply {
                    parsed.answers.forEach { (key, value) -> put(key, value) }
                }.toString(),
                pendingSync = false,
                v2ItemKey = run.itemKey,
            ),
        )
    }

    private suspend fun localActivityBytes(run: V2RunEntity): ByteArray {
        val item = db.items().all().firstOrNull { it.key == run.itemKey }
            ?: error("The local activity is no longer available.")
        val bytes = ActivityPackage.from(item, db.items().questions(run.itemKey), run.rulesVersion)
            .copy(activityId = run.activityId)
            .encode()
        require(bytes.size == run.activityBytes &&
            HardwareV2Repository.crc32Hex(bytes) == run.activityCrc32) {
            "The local activity no longer matches the package distributed for this run."
        }
        return bytes
    }

    /** Teacher review of a written-response submission; answers are already local. */
    suspend fun markReviewed(submissionId: String) = withProfileOwner(ownerProfileId, prefs) {
        val existing = db.submissions().find("v2:$submissionId") ?: return@withProfileOwner
        db.submissions().upsert(existing.copy(reviewed = true, status = "graded"))
    }

    // ------------------------------------------------------------------ student

    /** The current controller run, or null when the teacher has not scheduled one. */
    suspend fun availableRun(): V2RunState? = withProfileOwner(ownerProfileId, prefs) {
        if (!studentJoined()) return@withProfileOwner null
        // Room is the durable retry journal. A fresh student connection after
        // process death resumes finalized work before presenting the current run.
        try {
            reconcileFinalizedSubmissionsInternal()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A failed retry must not prevent showing the current run; the
            // finalized package remains in Room for the next connection.
        }
        val run = try {
            hardware.studentRunState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        run
            ?.takeIf { it.runId.isNotBlank() && it.activityId.isNotBlank() }
    }

    /**
     * Resolves a public QR locator only against a fresh, authenticated student
     * /run response. The bearer-authenticated endpoint enforces classroom
     * membership; none of the locator fields are treated as credentials.
     */
    suspend fun verifyStudentActivityLocator(
        hardwareId: String,
        classroomId: String,
        runId: String,
        activityId: String,
    ): VerifiedStudentActivityRun = withProfileOwner(ownerProfileId, prefs) {
        require(studentJoined()) { "Join the classroom before scanning an activity locator." }
        require(hardwareId.isNotBlank() && hardwareId == hardware.hardwareId()) {
            "This ACTIVITY locator belongs to a different trusted controller."
        }
        require(classroomId.isNotBlank() && classroomId == prefs.v2StudentClassroomId) {
            "This ACTIVITY locator belongs to a different classroom."
        }
        require(runId.isNotBlank() && activityId.isNotBlank()) {
            "The ACTIVITY locator is incomplete."
        }
        // This call goes through the student's authenticated HTTPS bearer
        // endpoint and is deliberately performed after every scan.
        val live = hardware.studentRunState()
        require(
            !live.complete &&
                live.classroomId == classroomId &&
                live.runId == runId &&
                live.activityId == activityId,
        ) { "No matching active run is available to this signed-in student." }
        VerifiedStudentActivityRun(
            run = live,
            rulesAccepted = hasAcceptedRules(live),
        )
    }

    suspend fun downloadedPackage(activityId: String): ActivityPackageEntity? = withProfileOwner(ownerProfileId, prefs) {
        db.activityPackages().find(activityId)
    }

    /** True only for this profile/student and the exact activity run + rules version. */
    suspend fun hasAcceptedRules(run: V2RunState): Boolean = withProfileOwner(ownerProfileId, prefs) {
        val profileId = acceptanceProfileId()
        val existing = db.activityAcceptances().find(profileId, run.runId, run.activityId)
        activityAcceptanceMatches(
            existing,
            profileId,
            prefs.studentNumber.trim(),
            run.runId,
            run.activityId,
            run.rulesVersion,
        )
    }

    /** Records acceptance before transfer while retaining the original time on retry. */
    suspend fun acceptRules(run: V2RunState, accepted: Boolean) = withProfileOwner(ownerProfileId, prefs) {
        require(accepted) { "Accept the activity rules before continuing." }
        require(run.runId.isNotBlank() && run.activityId.isNotBlank()) {
            "The activity run identity is incomplete."
        }
        val profileId = acceptanceProfileId()
        val studentId = prefs.studentNumber.trim()
        require(studentId.isNotBlank()) { "Sign in to a student profile before accepting activity rules." }
        val previous = db.activityAcceptances().find(profileId, run.runId, run.activityId)
        if (previous?.studentId == studentId && previous.rulesVersion == run.rulesVersion) {
            return@withProfileOwner
        }
        db.activityAcceptances().upsert(
            ActivityAcceptanceEntity(
                profileId = profileId,
                studentId = studentId,
                runId = run.runId,
                activityId = run.activityId,
                rulesVersion = run.rulesVersion,
                acceptedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    /**
     * Claims a regulated download lease, verifies both chunk and package CRCs,
     * acknowledges the download and marks readiness with the exact schedule.
     * Every step is retryable; a repeated call reuses the same identifiers.
     */
    suspend fun download(
        run: V2RunState,
        rulesAccepted: Boolean,
        compatible: Boolean,
        onProgress: (String) -> Unit = {},
    ): ActivityPackageEntity = withProfileOwner(ownerProfileId, prefs) {
        require(studentJoined()) { "Join the classroom first." }
        require(rulesAccepted && compatible) { "Accept the rules and confirm compatibility first." }
        acceptRules(run, accepted = true)
        require(hasAcceptedRules(run)) { "Accept the current activity rules before downloading." }
        onProgress("Waiting for a transfer slot")
        hardware.awaitTransferLease("download")
        onProgress("Downloading activity")
        val (bytes, crc) = hardware.downloadActivity(run.activityId)
        onProgress("Verifying package")
        val decoded = ActivityPackage.decode(bytes)
        require(decoded.activityId == run.activityId) { "The controller returned a different activity." }
        hardware.acknowledgeDownload(run.activityId, crc)
        onProgress("Marking ready")
        hardware.markReady(run, rulesAccepted = true, compatible = true)
        val existing = db.activityPackages().find(run.activityId)
        val row = ActivityPackageEntity(
            activityId = run.activityId,
            runId = run.runId,
            classroomId = prefs.v2StudentClassroomId,
            title = decoded.title.ifBlank { existing?.title.orEmpty() },
            instructions = decoded.instructions,
            kind = decoded.kind,
            durationMin = decoded.durationMin,
            startAtMs = run.startAtMs,
            deadlineAtMs = run.deadlineAtMs,
            rulesVersion = run.rulesVersion,
            crc32 = crc,
            payloadJson = bytes.toString(Charsets.UTF_8),
            state = existing?.state ?: "ready",
            submissionId = existing?.submissionId?.ifBlank { null }
                ?: HardwareV2Repository.newIdentifier("sub-"),
            answersJson = existing?.answersJson ?: "{}",
            text = existing?.text.orEmpty(),
            finalizedPayloadBase64 = existing?.finalizedPayloadBase64,
            finalizedAtMs = existing?.finalizedAtMs,
            updatedAtMs = System.currentTimeMillis(),
            // Only a first verified package download may establish the local schedule
            // anchor. Re-downloading must not silently repair a missing/rebooted anchor.
            scheduleAnchorWallMs = existing?.scheduleAnchorWallMs
                ?: System.currentTimeMillis().takeIf { existing == null },
            scheduleAnchorElapsedMs = existing?.scheduleAnchorElapsedMs
                ?: SystemClock.elapsedRealtime().takeIf { existing == null },
        )
        db.activityPackages().upsert(row)
        row
    }

    suspend fun saveAnswer(activityId: String, questionId: Int, value: String) = withProfileOwner(ownerProfileId, prefs) {
        val existing = db.activityPackages().find(activityId) ?: return@withProfileOwner
        val now = trustedScheduleNow(existing)
        require(existing.finalizedPayloadBase64 == null) {
            "This submission is finalized. Re-download or contact your teacher before changing it."
        }
        require(now >= existing.startAtMs) { "This activity has not started yet." }
        require(now <= existing.deadlineAtMs) {
            "The activity deadline has passed. Your saved answers remain on this device."
        }
        val answers = JSONObject(existing.answersJson).put(questionId.toString(), value)
        db.activityPackages().saveAnswers(
            activityId = activityId,
            answers = answers.toString(),
            text = existing.text,
            state = existing.state,
            atMs = now,
        )
    }

    suspend fun saveText(activityId: String, value: String) = withProfileOwner(ownerProfileId, prefs) {
        val existing = db.activityPackages().find(activityId) ?: return@withProfileOwner
        val now = trustedScheduleNow(existing)
        require(existing.finalizedPayloadBase64 == null) {
            "This submission is finalized. Re-download or contact your teacher before changing it."
        }
        require(now >= existing.startAtMs) { "This activity has not started yet." }
        require(now <= existing.deadlineAtMs) {
            "The activity deadline has passed. Your saved answers remain on this device."
        }
        db.activityPackages().saveAnswers(
            activityId = activityId,
            answers = existing.answersJson,
            text = value,
            state = existing.state,
            atMs = now,
        )
    }

    /**
     * Serializes the saved answers once, retains those immutable bytes in Room,
     * uploads them through the volatile phone relay, and polls the teacher's
     * delivery receipt with [refreshReceipt].
     */
    suspend fun submit(activityId: String, onProgress: (String) -> Unit = {}): ActivityPackageEntity =
        withProfileOwner(ownerProfileId, prefs) {
            require(studentJoined()) { "Join the classroom first." }
            val existing = db.activityPackages().find(activityId)
                ?: error("Download the activity before submitting it.")
            if (existing.finalizedPayloadBase64 != null) {
                return@withProfileOwner retryFinalizedSubmission(
                    existing = existing,
                    onProgress = onProgress,
                    queueTimeoutMs = HardwareV2Repository.QUEUE_WAIT_TIMEOUT_MS,
                ) ?: existing
            }
            require(existing.state != "uploading") {
                "An older upload is incomplete, but its original bytes were not saved. Do not start a replacement upload; ask your teacher to reconcile its receipt."
            }
            // Only a new payload reaches this branch; finalized bytes returned
            // above are immutable and can safely resume after the deadline.
            val now = trustedScheduleNow(existing)
            val encoded = run {
                require(now >= existing.startAtMs) { "This activity has not started yet." }
                require(now <= existing.deadlineAtMs) {
                    "The activity deadline has passed. A submission not finalized before the deadline cannot be started."
                }
                val packageModel = SubmissionPackage(
                    submissionId = existing.submissionId.ifBlank {
                        HardwareV2Repository.newIdentifier("sub-")
                    },
                    runId = existing.runId,
                    activityId = activityId,
                    studentNumber = prefs.studentNumber,
                    studentName = prefs.studentName,
                    submittedAtMs = now,
                    answers = answerMap(existing.answersJson),
                    text = existing.text,
                )
                val payload = Base64.encodeToString(packageModel.encode(), Base64.NO_WRAP)
                db.activityPackages().upsert(
                    existing.copy(
                        submissionId = packageModel.submissionId,
                        finalizedPayloadBase64 = payload,
                        finalizedAtMs = now,
                        state = "uploading",
                        updatedAtMs = now,
                    ),
                )
                payload
            }
            retryFinalizedSubmission(
                existing = db.activityPackages().find(activityId) ?: existing.copy(
                    finalizedPayloadBase64 = encoded,
                ),
                onProgress = onProgress,
                queueTimeoutMs = HardwareV2Repository.QUEUE_WAIT_TIMEOUT_MS,
            ) ?: db.activityPackages().find(activityId) ?: existing
        }

    /**
     * Retries every non-terminal finalized package from Room. Bytes and IDs are
     * immutable, so interrupted transfers can safely be replayed with the
     * authenticated student repository. Failures stay local and are retried on
     * the next student connection; one failed package does not block others.
     */
    suspend fun reconcileFinalizedSubmissions(): Int = withProfileOwner(ownerProfileId, prefs) {
        if (!studentJoined()) return@withProfileOwner 0
        reconcileFinalizedSubmissionsInternal()
    }

    private suspend fun reconcileFinalizedSubmissionsInternal(): Int {
        val pending = db.activityPackages().observe().first()
            .filter { it.finalizedPayloadBase64 != null && it.state != "confirmed" }
        var reconciled = 0
        pending.forEach { row ->
            try {
                retryFinalizedSubmission(
                    existing = row,
                    onProgress = {},
                    // Automatic attempts are bounded. The durable Room row remains
                    // pending if no lease is immediately available.
                    queueTimeoutMs = AUTO_RETRY_QUEUE_TIMEOUT_MS,
                )
                reconciled++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep this row pending and continue reconciling other work.
            }
        }
        return reconciled
    }

    private suspend fun retryFinalizedSubmission(
        existing: ActivityPackageEntity,
        onProgress: (String) -> Unit,
        queueTimeoutMs: Long,
    ): ActivityPackageEntity? {
        val encoded = existing.finalizedPayloadBase64 ?: return existing
        if (existing.state in setOf("hardware", "delivered")) {
            val receipt = refreshReceipt(existing.activityId)
            if (receipt?.state in setOf("hardware", "delivered", "confirmed")) return receipt
        } else if (existing.state == "confirmed") {
            return existing
        }

        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        require(bytes.isNotEmpty()) { "The saved submission payload is empty." }
        val immutableSubmission = SubmissionPackage.decode(bytes)
        require(
            immutableSubmission.submissionId == existing.submissionId &&
                immutableSubmission.runId == existing.runId &&
                immutableSubmission.activityId == existing.activityId,
        ) { "The saved submission identity does not match its activity." }
        db.activityPackages().advanceReceiptState(
            existing.activityId,
            "uploading",
            System.currentTimeMillis(),
        )
        onProgress("Preparing volatile relay upload")
        // Admission still governs transfer concurrency. Its lease controls
        // access only; payload bytes remain phone-local and relay-volatile.
        hardware.awaitTransferLease("upload", timeoutMs = queueTimeoutMs)
        onProgress("Uploading submission")
        hardware.uploadRelaySubmission(immutableSubmission.submissionId, existing.runId, bytes)
        db.activityPackages().advanceReceiptState(
            existing.activityId,
            "hardware",
            System.currentTimeMillis(),
        )
        return refreshReceipt(existing.activityId) ?: db.activityPackages().find(existing.activityId)
    }

    /** Re-reads the authenticated relay receipt and advances local state without regression. */
    suspend fun refreshReceipt(activityId: String): ActivityPackageEntity? = withProfileOwner(ownerProfileId, prefs) {
        val existing = db.activityPackages().find(activityId) ?: return@withProfileOwner null
        if (existing.state !in setOf("hardware", "delivered", "confirmed")) return@withProfileOwner existing
        if (existing.state == "confirmed") return@withProfileOwner existing
        val receipt = try {
            hardware.relaySubmissionReceipt(existing.submissionId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return@withProfileOwner existing
        val nextState = when (receipt.optString("state")) {
            "uploading", "verifying", "persisted", "received", "verified" -> "hardware"
            "delivered", "acknowledged", "complete" -> "confirmed"
            else -> return@withProfileOwner existing
        }
        db.activityPackages().advanceReceiptState(activityId, nextState, System.currentTimeMillis())
        db.activityPackages().find(activityId)
    }

    // ------------------------------------------------------------------ helpers

    private fun answerMap(json: String): Map<String, String> = runCatching {
        val libObject = org.json.JSONObject(json)
        parseAnswers(libObject)
    }.getOrDefault(emptyMap())

    private fun acceptanceProfileId(): String =
        ownerProfileId?.trim()?.takeIf(String::isNotBlank)
            ?: prefs.activeDataProfileId.takeIf(String::isNotBlank)
            ?: error("A profile-scoped student session is required to accept activity rules.")

    /**
     * Wall-clock changes during the current boot cannot extend or shorten an activity.
     * Missing, invalid, or rebooted anchors fail closed rather than falling back to wall time.
     */
    private fun trustedScheduleNow(item: ActivityPackageEntity): Long {
        return activityScheduleNow(
            wallAnchorMs = item.scheduleAnchorWallMs,
            elapsedAnchorMs = item.scheduleAnchorElapsedMs,
            elapsedNowMs = SystemClock.elapsedRealtime(),
            wallNowMs = System.currentTimeMillis(),
        )
    }

    private fun parseAnswers(libObject: org.json.JSONObject): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val iterator = libObject.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            map[key] = libObject.optString(key)
        }
        return map
    }

    companion object {
        const val RULES_VERSION = 1
        private val RECEIVED_STATES = setOf("persisted", "delivered", "acknowledged")
        private const val AUTO_RETRY_QUEUE_TIMEOUT_MS = 1_000L
        private const val RELAY_MANIFEST_POLLS = 20
        private const val RELAY_POLL_INTERVAL_MS = 1_000L
        private const val MAX_RELAY_ACTIVITY_BYTES = HardwareV2Repository.MAX_RELAY_ACTIVITY_BYTES
        private const val MAX_RELAY_SUBMISSION_BYTES = HardwareV2Repository.MAX_RELAY_SUBMISSION_BYTES
        private const val MAX_RELAY_CHUNKS = 256

        /**
         * Scores the questions whose answer key is cached locally. Written
         * responses have no key and are left for teacher review.
         */
        fun scoreObjective(questions: List<QuestionEntity>, answers: Map<String, String>): Pair<Int, Int> {
            val ordered = questions.sortedBy { it.position }
            var score = 0
            var total = 0
            ordered.forEachIndexed { index, question ->
                val given = answers[(index + 1).toString()].orEmpty().trim()
                if (question.type == "mc") {
                    total++
                    if (given.isNotEmpty() && given == question.correct.toString()) score++
                } else if (question.keys.trim() != "[]") {
                    total++
                    val accepted = runCatching {
                        val array = JSONArray(question.keys)
                        (0 until array.length()).map { array.optString(it).trim() }
                    }.getOrDefault(emptyList())
                    if (given.isNotEmpty() && accepted.any { it.equals(given, ignoreCase = true) }) score++
                }
            }
            return score to total
        }

        fun localSubmissionKey(submissionId: String): String = "v2:$submissionId"
    }
}

data class VerifiedStudentActivityRun(
    val run: V2RunState,
    val rulesAccepted: Boolean,
)

internal fun activityAcceptanceMatches(
    acceptance: ActivityAcceptanceEntity?,
    profileId: String,
    studentId: String,
    runId: String,
    activityId: String,
    rulesVersion: Int,
): Boolean = acceptance != null &&
    profileId.isNotBlank() &&
    studentId.isNotBlank() &&
    acceptance.profileId == profileId &&
    acceptance.studentId == studentId &&
    acceptance.runId == runId &&
    acceptance.activityId == activityId &&
    acceptance.rulesVersion == rulesVersion

@Suppress("UNUSED_PARAMETER")
internal fun activityScheduleNow(
    wallAnchorMs: Long?,
    elapsedAnchorMs: Long?,
    elapsedNowMs: Long,
    wallNowMs: Long,
): Long {
    val wallAnchor = wallAnchorMs
        ?: error("Activity clock state is missing. Ask your teacher to verify the schedule.")
    require(wallAnchor > 0L) {
        "Activity clock state is invalid. Ask your teacher to verify the schedule."
    }
    val anchor = elapsedAnchorMs
        ?: error("Activity clock state is incomplete. Ask your teacher to verify the schedule.")
    require(anchor >= 0L && elapsedNowMs >= 0L) {
        "Activity clock state is invalid. Ask your teacher to verify the schedule."
    }
    require(elapsedNowMs >= anchor) {
        "The device restarted during this activity. Keep your saved answers and ask your teacher to verify the deadline."
    }
    return wallAnchor + (elapsedNowMs - anchor)
}
