package com.sntch.app.data

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.util.LinkedHashMap
import java.util.Locale
import java.util.zip.CRC32

data class V2Classroom(val id: String, val name: String, val code: String)

data class V2Review(val profileId: String, val installationId: String, val studentNumber: String, val reason: String)

data class V2Member(val profileId: String, val installationId: String, val studentNumber: String, val revoked: Boolean)

data class V2ClassroomState(
    val activeId: String,
    val activeCode: String,
    val enrollmentOpen: Boolean,
    val autoApprove: Boolean,
    val participants: Int,
    val activeSlots: Int,
    val waiting: Int,
    val pending: Int,
    val classrooms: List<V2Classroom>,
    val reviews: List<V2Review>,
    val members: List<V2Member>,
)

data class V2AdmissionState(
    val classroomId: String,
    val classroomCode: String,
    val profileId: String,
    /** authorized | pending */
    val admission: String,
    /** none | waiting | active */
    val queueState: String,
    val purpose: String,
    val position: Int,
    val reason: String,
)

data class V2RunState(
    val runId: String,
    val classroomId: String,
    val activityId: String,
    val startAtMs: Long,
    val deadlineAtMs: Long,
    val rulesVersion: Int,
    val complete: Boolean,
    val ready: Int,
    val phase: String,
    /** Monotonic controller revision when supplied by v2 firmware; zero for older fixtures. */
    val revision: Long = 0L,
)

data class V2SubmissionRef(
    val id: String,
    val participantId: String,
    val receipt: V2PackageReceipt,
)

data class V2PackageReceipt(
    val id: String,
    val bytes: Int,
    val crc32: String,
    val chunks: Int,
    val nextChunk: Int,
    val verifiedChunks: Int,
    /** uploading | verifying | persisted | delivered | acknowledged */
    val state: String,
    val downloadAcknowledged: Boolean,
)

internal enum class TeacherHeartbeatStatus { Idle, Verified, Unconfirmed, RecoveryPending, ClockRejected }

/**
 * HTTPS v2 hardware workflows shared by the teacher and student applications.
 *
 * The v2 firmware is the classroom/admission/package/run layer; it deliberately
 * exposes no academic records. This repository therefore complements, rather
 * than replaces, the controller's academic API. Tokens are only ever persisted
 * after the firmware accepted them, and every package byte is verified against
 * the manifest CRC before it is acknowledged.
 */
class HardwareV2Repository(
    private val prefs: AppPrefs,
    private val apiFor: (ControllerTrust?) -> V2Transport = { trust ->
        HardwareV2Api(requireNotNull(trust) { "Import the controller trust record first." })
    },
    private val installationId: () -> String,
    private val installationKey: () -> String,
) {
    /**
     * A run poll may finish after a newer poll or mutation response. Keep the
     * latest controller snapshot per run so that late responses cannot roll UI
     * state back. Firmware run IDs are unique; this cache is intentionally
     * process-local because controller revisions are process-local too.
     */
    private val runSnapshots = LinkedHashMap<String, V2RunState>()
    private val runSnapshotsLock = Any()
    private val teacherSessionLock = Mutex()
    private val _teacherHeartbeatStatus = MutableStateFlow(TeacherHeartbeatStatus.Idle)
    internal val teacherHeartbeatStatus = _teacherHeartbeatStatus.asStateFlow()

    fun trust(): ControllerTrust? = runCatching { loadSavedTrust() }.getOrNull()

    private fun loadSavedTrust(): ControllerTrust? {
        val trustJson = prefs.controllerTrustJson
        val certificatePem = prefs.controllerCertificatePem
        if (trustJson.isBlank() && certificatePem.isBlank()) return null
        require(trustJson.isNotBlank() && certificatePem.isNotBlank()) { "Incomplete controller trust." }
        return ControllerTrust.parse(JSONObject(trustJson), certificatePem)
    }

    fun hardwareId(): String = prefs.v2HardwareId

    /** True only while a persisted same-boot monotonic clock anchor is available. */
    fun recoveryTimeVerified(): Boolean = prefs.recoveryClockAnchor != null

    /** This installation's firmware-safe identifier, shown to the teacher for grants. */
    fun installationCode(): String = installationId()

    fun savedClassroomId(): String = prefs.v2StudentClassroomId

    fun teacherPaired(): Boolean = prefs.v2TeacherToken.isNotBlank()

    /** Probes the pinned controller and verifies its live hardware identity before connection proceeds. */
    suspend fun verifyControllerIdentity(
        onStage: (ControllerConnectionStage) -> Unit = {},
    ): HardwareCapabilities = withContext(Dispatchers.IO) {
        onStage(ControllerConnectionStage.IDENTITY)
        val trusted = try {
            loadSavedTrust()
        } catch (failure: Exception) {
            val (stage, message) = when (failure) {
                is CertificateNotYetValidException -> ConnectionStage.TlsFailed to
                    "The saved controller certificate is not yet valid. Check that automatic date and time is enabled on this phone, then retry."
                is CertificateExpiredException -> ConnectionStage.TlsFailed to
                    "The saved controller certificate has expired. Ask the controller operator for updated trust information."
                else -> ConnectionStage.IdentityFailed to
                    "The saved controller trust record is invalid. Check it in Controller Trust."
            }
            throw ConnectionFailure(
                stage,
                message,
                cause = ControllerConnectionException(ControllerConnectionStage.IDENTITY, failure),
            )
        } ?: throw ConnectionFailure(
            ConnectionStage.IdentityFailed,
            "No controller trust record is saved. Set it up in Controller Trust.",
        )
        val client = apiFor(trusted)
        val capabilities = if (client is HardwareV2Api) client.capabilities(onStage) else client.capabilities()
        onStage(ControllerConnectionStage.IDENTITY)
        if (capabilities.hardwareId != trusted.hardwareId) {
            throw ConnectionFailure(
                ConnectionStage.IdentityFailed,
                "The responding device does not match the trusted controller identity.",
            )
        }
        capabilities
    }

    /** Only a user-requested retry may renew a rejected teacher session. */
    internal suspend fun verifySavedRole(retryTeacher: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        when {
            prefs.role == "teacher" && teacherPaired() -> {
                teacherSessionLock.withLock {
                    verifyTeacherSession(requireApi(), retryTeacher)
                }
            }
            prefs.role == "student" && studentAdmitted() -> {
                studentAdmission()
                true
            }
            else -> false
        }
    }

    suspend fun teacherConnection(retryTeacher: Boolean = false): HardwareCapabilities = withContext(Dispatchers.IO) {
        teacherSessionLock.withLock {
            val client = requireApi()
            val capabilities = client.capabilities()
            check(verifyTeacherSession(client, retryTeacher)) { "Pair this device with the classroom hardware first." }
            capabilities
        }
    }

    /** Caller holds [teacherSessionLock] so trust updates and competing pairing requests cannot interleave. */
    private fun verifyTeacherSession(client: V2Transport, retry: Boolean): Boolean {
        val profileId = prefs.activeDataProfileId
        val token = prefs.v2TeacherToken
        if (token.isBlank()) return false
        val role = prefs.role
        try {
            client.teacherState(token)
            return prefs.v2TeacherToken == token && prefs.activeDataProfileId == profileId && prefs.role == role
        } catch (failure: HardwareApiError) {
            if (!failure.rejectsTeacherSession()) throw failure
            // Keep encrypted session data and classroom/run IDs. A rejected bearer is
            // only renewed by Retry, using the existing installation binding once.
            Log.w("SntchConnection", "operation=teacher_verify outcome=bearer_rejected status=401")
            if (!retry || !teacherSessionStillActive(profileId, token)) throw failure
            val pairingProfile = profileId.ifBlank { prefs.teacherEmail.ifBlank { "teacher" } }
            val replacement = requestTeacherPair(client, pairingProfile, null, null)
            if (!prefs.replaceV2TeacherToken(profileId, "teacher", token, replacement.token)) return false
            Log.i("SntchConnection", "operation=teacher_retry outcome=session_renewed")
            return true
        }
    }

    fun studentAdmitted(): Boolean = prefs.v2StudentBearer.isNotBlank()

    /**
     * Validates the public trust artifacts against the live controller before
     * any PIN, invitation or administrator key is sent, then keeps them for
     * later sessions. The identity check happens inside [HardwareV2Api].
     */
    suspend fun attachTrust(trustJson: String, certificatePem: String): ControllerTrust = withContext(Dispatchers.IO) {
        val trust = ControllerTrust.parse(JSONObject(trustJson), certificatePem)
        val capabilities = apiFor(trust).capabilities()
        require(capabilities.hardwareId == trust.hardwareId) {
            "The trusted certificate responded as a different SNTCH device."
        }
        teacherSessionLock.withLock {
            if (prefs.v2HardwareId.isNotBlank() && prefs.v2HardwareId != trust.hardwareId) {
                prefs.clearV2TeacherSession()
                prefs.clearV2StudentSession()
                prefs.clearRecoveryClockAnchor()
            }
            prefs.controllerTrustJson = trustJson
            prefs.controllerCertificatePem = certificatePem
            prefs.v2HardwareId = trust.hardwareId
        }
        trust
    }

    suspend fun pairTeacher(localProfileId: String, pin: String?, invitation: String?): TeacherPairingResult =
        withContext(Dispatchers.IO) {
            teacherSessionLock.withLock {
                val owner = prefs.activeDataProfileId
                val role = prefs.role
                val token = prefs.v2TeacherToken
                require(owner.isBlank() || owner == localProfileId) { "This teacher profile is no longer active." }
                val result = requestTeacherPair(requireApi(), localProfileId, pin, invitation)
                check(prefs.replaceV2TeacherToken(owner, role, token, result.token)) {
                    "This teacher profile is no longer active."
                }
                Log.i("SntchConnection", "operation=teacher_pair outcome=session_saved")
                result
            }
        }

    private fun requestTeacherPair(
        client: V2Transport,
        localProfileId: String,
        pin: String?,
        invitation: String?,
    ): TeacherPairingResult = try {
        client.pairTeacher(
            pin = pin,
            invitation = invitation,
            profileId = profileIdentifier(localProfileId),
            installationId = installationId(),
            installationKey = installationKey(),
        )
    } catch (failure: Exception) {
        if (failure is CancellationException) throw failure
        logTeacherFailure(if (pin == null) "teacher_reconnect" else "teacher_pair", failure)
        throw failure
    }

    suspend fun signOutTeacher() = withContext(Dispatchers.IO) {
        teacherSessionLock.withLock {
            val token = prefs.v2TeacherToken
            if (token.isNotBlank()) runCatching { requireApi().logout(token) }
            if (prefs.v2TeacherToken == token) prefs.clearV2TeacherSession()
        }
    }

    /** Sends one checkpoint for a live classroom; never renews auth or retries the mutation. */
    internal suspend fun maintainTeacherHeartbeat() = withContext(Dispatchers.IO) {
        teacherSessionLock.withLock { checkpointTeacherClassroom() }
    }

    private suspend fun checkpointTeacherClassroom() {
        if (prefs.role != "teacher") return
        val owner = prefs.activeDataProfileId
        val token = prefs.v2TeacherToken
        if (token.isBlank()) return
        try {
            val client = requireApi()
            val capabilities = client.capabilities()
            if (capabilities.pairingOnlyMode) {
                _teacherHeartbeatStatus.value = TeacherHeartbeatStatus.Idle
                return
            }
            val state = client.teacherState(token)
            if (!teacherSessionStillActive(owner, token)) return
            if (!state.optBoolean("storageHealthy", false)) {
                _teacherHeartbeatStatus.value = TeacherHeartbeatStatus.Unconfirmed
                return
            }
            if (state.optString("recovery") == "pending") {
                _teacherHeartbeatStatus.value = TeacherHeartbeatStatus.RecoveryPending
                return
            }
            if (state.optJSONObject("admission")?.optString("classroomId").isNullOrBlank()) {
                _teacherHeartbeatStatus.value = TeacherHeartbeatStatus.Idle
                return
            }
            currentCoroutineContext().ensureActive()
            val anchor = prefs.recoveryClockAnchor
            val elapsed = SystemClock.elapsedRealtime()
            val trustedTime = anchor?.let { (wall, anchoredElapsed) -> wall + (elapsed - anchoredElapsed) }
                ?: System.currentTimeMillis()
            require(trustedTime > 0L) { "A reliable clock is required before sending a heartbeat." }
            client.heartbeat(token, trustedTime)
            if (!teacherSessionStillActive(owner, token)) return
            if (anchor == null) prefs.saveRecoveryClockAnchor(trustedTime, elapsed)
            if (_teacherHeartbeatStatus.value != TeacherHeartbeatStatus.Verified) {
                Log.i("SntchConnection", "operation=teacher_heartbeat outcome=checkpoint_verified")
            }
            _teacherHeartbeatStatus.value = TeacherHeartbeatStatus.Verified
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            if (teacherSessionStillActive(owner, token)) {
                _teacherHeartbeatStatus.value = when ((failure as? HardwareApiError)?.code) {
                    "CLOCK_DISCONTINUITY" -> {
                        prefs.clearRecoveryClockAnchor()
                        TeacherHeartbeatStatus.ClockRejected
                    }
                    "RECOVERY_PENDING" -> TeacherHeartbeatStatus.RecoveryPending
                    else -> TeacherHeartbeatStatus.Unconfirmed
                }
            }
            logTeacherFailure("teacher_heartbeat", failure)
        }
    }

    private fun teacherSessionStillActive(owner: String, token: String): Boolean =
        prefs.role == "teacher" && prefs.activeDataProfileId == owner && prefs.v2TeacherToken == token

    private fun logTeacherFailure(operation: String, failure: Exception) {
        val detail = when (failure) {
            is HardwareApiError -> "status=${failure.status} reason=" + when {
                failure.rejectsTeacherSession() -> "bearer_rejected"
                failure.code == "PAIR_DENIED" -> "pairing_denied"
                failure.code == "PAIR_RATE_LIMITED" -> "pairing_rate_limited"
                failure.code == "CLOCK_DISCONTINUITY" -> "clock_discontinuity"
                failure.code == "RECOVERY_PENDING" -> "recovery_pending"
                failure.code == "STORAGE_UNAVAILABLE" -> "storage_unavailable"
                else -> "request_failed"
            }
            is ControllerConnectionException -> "stage=${failure.stage}"
            else -> "exception=${failure.javaClass.simpleName}"
        }
        Log.w("SntchConnection", "operation=$operation outcome=failed $detail")
    }

    suspend fun recover(teacherTimeMs: Long, timeVerified: Boolean): V2ClassroomState = withContext(Dispatchers.IO) {
        val client = requireHealthyApi()
        val anchor = prefs.recoveryClockAnchor
        val elapsed = SystemClock.elapsedRealtime()
        val trustedTime = anchor?.let { (wall, anchoredElapsed) -> wall + (elapsed - anchoredElapsed) }
        check(!timeVerified || trustedTime != null) { "The phone’s recovery clock anchor is no longer valid." }
        val verified = timeVerified && trustedTime != null
        try {
            client.recover(teacherToken(), trustedTime ?: teacherTimeMs, verified)
        } catch (failure: HardwareApiError) {
            if (failure.code == "CLOCK_DISCONTINUITY") prefs.clearRecoveryClockAnchor()
            throw failure
        }
        if (!verified) prefs.clearRecoveryClockAnchor()
        classroomState()
    }

    suspend fun classroomState(): V2ClassroomState = withContext(Dispatchers.IO) {
        parseClassroomState(requireHealthyApi().classrooms(teacherToken()))
    }

    suspend fun createClassroom(name: String): V2Classroom = withContext(Dispatchers.IO) {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 64) { "Enter a classroom name of up to 64 characters." }
        val id = newIdentifier("cls-")
        val response = requireHealthyApi().createClassroom(teacherToken(), id, clean)
        val classroom = V2Classroom(id, clean, response.optString("classroomCode"))
        prefs.v2ClassroomId = id
        classroom
    }

    suspend fun openClassroom(classroomId: String) = withContext(Dispatchers.IO) {
        requireHealthyApi().openClassroom(teacherToken(), classroomId)
        prefs.v2ClassroomId = classroomId
        Unit
    }

    suspend fun setEnrollment(enrollmentOpen: Boolean?, autoApprove: Boolean?): V2ClassroomState =
        withContext(Dispatchers.IO) {
            parseClassroomState(requireHealthyApi().setEnrollmentPolicy(teacherToken(), enrollmentOpen, autoApprove))
        }

    suspend fun rotateCode(): V2ClassroomState = withContext(Dispatchers.IO) {
        parseClassroomState(requireHealthyApi().rotateClassroomCode(teacherToken()))
    }

    suspend fun grant(localProfileId: String, studentInstallationId: String, studentNumber: String): String =
        withContext(Dispatchers.IO) {
            val response = requireHealthyApi().grantStudent(
                teacherToken(),
                profileIdentifier(localProfileId),
                studentInstallationId,
                studentNumber,
            )
            response.optString("grant").also { require(it.isNotBlank()) { "Controller returned no grant." } }
        }

    suspend fun review(localProfileId: String, studentInstallationId: String, approve: Boolean) =
        withContext(Dispatchers.IO) {
            requireHealthyApi().reviewStudent(teacherToken(), profileIdentifier(localProfileId), studentInstallationId, approve)
            Unit
        }

    suspend fun revoke(localProfileId: String) = withContext(Dispatchers.IO) {
        requireHealthyApi().revokeStudent(teacherToken(), profileIdentifier(localProfileId))
        Unit
    }

    suspend fun configureRun(
        activityId: String,
        startAtMs: Long,
        deadlineAtMs: Long,
        rulesVersion: Int,
        runId: String = newIdentifier("run-"),
    ): V2RunState = withContext(Dispatchers.IO) {
        val response = requireHealthyApi().configureRun(teacherToken(), runId, activityId, startAtMs, deadlineAtMs, rulesVersion)
        prefs.v2RunId = runId
        parseRun(response)
    }

    suspend fun runState(): V2RunState = withContext(Dispatchers.IO) {
        parseRun(requireHealthyApi().runState(token = teacherToken(), studentBearer = null))
    }

    suspend fun completeRun(runId: String): V2RunState = withContext(Dispatchers.IO) {
        val api = requireHealthyApi()
        val token = teacherToken()
        val active = parseRun(api.runState(token = token, studentBearer = null))
        require(active.runId.isBlank() || active.runId == runId) {
            "The controller's active run changed. Refresh the run status before completing it."
        }
        parseRun(api.completeRun(token, runId))
    }

    /** Teacher upload. Resumes from the controller's nextChunk, then commits until persisted. */
    suspend fun uploadActivity(activityId: String, bytes: ByteArray): V2PackageReceipt =
        withContext(Dispatchers.IO) {
            val api = requireHealthyApi()
            val limit = requireHealthyStorage(api.capabilities()).activityMaxBytes
            require(bytes.isNotEmpty() && bytes.size <= limit) { "Activity package must be 1..$limit bytes." }
            transmit(api, teacherToken(), "activity", activityId, bytes) {
                put("audience", "student")
            }
        }

    /** Student download of the currently scheduled activity package. */
    suspend fun downloadActivity(activityId: String): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val bearer = studentBearer()
        val api = requireHealthyApi()
        val manifest = receipt(api.getPackageManifest(bearer, "activity", activityId))
        require(manifest.state == "persisted" || manifest.state == "delivered" || manifest.state == "acknowledged") {
            "The controller has not finished verifying this activity package."
        }
        val bytes = fetchBytes(api, bearer, "activity", activityId, manifest)
        bytes to manifest.crc32
    }

    suspend fun acknowledgeDownload(activityId: String, crc32: String) = withContext(Dispatchers.IO) {
        requireHealthyApi().acknowledgeActivity(studentBearer(), activityId, crc32)
        Unit
    }

    /** Teacher listing of the current run's submission manifests and receipt phases. */
    suspend fun listSubmissions(): List<V2SubmissionRef> = withContext(Dispatchers.IO) {
        val array = requireHealthyApi().listSubmissions(teacherToken()).optJSONArray("submissions") ?: JSONArray()
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapNotNull { item ->
            val id = item.optString("id")
            if (id.isBlank()) null else V2SubmissionRef(id, item.optString("participantId"), receipt(item))
        }
    }

    suspend fun listArchivedRuns(): List<V2RunState> = withContext(Dispatchers.IO) {
        val runs = requireHealthyApi().listArchivedRuns(teacherToken()).optJSONArray("runs") ?: JSONArray()
        (0 until runs.length()).mapNotNull { runs.optJSONObject(it) }.map(::parseRun)
    }

    suspend fun listArchivedSubmissions(classroomId: String, runId: String): List<V2SubmissionRef> =
        withContext(Dispatchers.IO) {
            val array = requireHealthyApi().listArchivedSubmissions(teacherToken(), classroomId, runId)
                .optJSONArray("submissions") ?: JSONArray()
            (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapNotNull { item ->
                item.optString("id").takeIf(String::isNotBlank)?.let {
                    V2SubmissionRef(it, item.optString("participantId"), receipt(item))
                }
            }
        }

    suspend fun downloadArchivedSubmission(
        classroomId: String,
        runId: String,
        submissionId: String,
    ): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val token = teacherToken()
        val api = requireHealthyApi()
        val manifest = receipt(
            api.getArchivedSubmissionRecord(token, classroomId, runId, submissionId, "manifest"),
        )
        require(manifest.state == "persisted" || manifest.state == "delivered" || manifest.state == "acknowledged") {
            "The controller has not persisted this archived submission."
        }
        val output = ByteArrayOutputStream(manifest.bytes)
        repeat(manifest.chunks) { index ->
            output.write(api.getArchivedSubmissionChunk(token, classroomId, runId, submissionId, index))
        }
        val bytes = output.toByteArray()
        require(bytes.size == manifest.bytes && crc32Hex(bytes) == manifest.crc32) {
            "The archived submission failed integrity verification."
        }
        bytes to manifest.crc32
    }

    suspend fun reconcileArchivedSubmission(
        classroomId: String,
        runId: String,
        submissionId: String,
        crc32: String,
        acknowledge: Boolean,
    ): V2PackageReceipt = withContext(Dispatchers.IO) {
        receipt(
            requireHealthyApi().reconcileArchivedSubmission(
                teacherToken(), classroomId, runId, submissionId,
                if (acknowledge) "ack" else "delivery", crc32,
            ),
        )
    }

    /** Teacher download of a persisted submission, verified against its manifest CRC. */
    suspend fun downloadSubmission(submissionId: String): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val api = requireHealthyApi()
        val token = teacherToken()
        val manifest = receipt(api.getPackageManifest(token, "submission", submissionId))
        require(manifest.state == "persisted" || manifest.state == "delivered" || manifest.state == "acknowledged") {
            "The controller has not persisted this submission yet."
        }
        fetchBytes(api, token, "submission", submissionId, manifest) to manifest.crc32
    }

    /** Receipt polling by either role. Students may read their own submission receipt. */
    suspend fun submissionReceipt(submissionId: String, asTeacher: Boolean): V2PackageReceipt =
        withContext(Dispatchers.IO) {
            val token = if (asTeacher) teacherToken() else studentBearer()
            receipt(requireHealthyApi().packageReceipt(token, "submission", submissionId))
        }

    suspend fun studentAdmission(): V2AdmissionState = withContext(Dispatchers.IO) {
        parseAdmission(requireHealthyApi().studentAdmission(studentBearer()))
    }

    suspend fun join(profileId: String, classroomId: String, grant: String): V2AdmissionState =
        withContext(Dispatchers.IO) {
            val response = requireHealthyApi().joinAdmission(
                grant = grant,
                classroomId = classroomId,
                profileId = profileIdentifier(profileId),
                installationId = installationId(),
            )
            prefs.v2StudentBearer = grant
            prefs.v2StudentClassroomId = classroomId
            parseAdmission(response)
        }

    suspend fun signOutStudent() = withContext(Dispatchers.IO) {
        val bearer = prefs.v2StudentBearer
        if (bearer.isNotBlank()) runCatching { requireApi().cancelStudentTransfer(bearer) }
        prefs.clearV2StudentSession()
    }

    /**
     * Request a regulated lease and wait until active. A failed poll or caller
     * cancellation leaves the controller's FCFS queue entry intact; retrying
     * this same purpose is idempotent, while [cancelTransfer] is an explicit
     * user action.
     */
    suspend fun awaitTransferLease(purpose: String, timeoutMs: Long = QUEUE_WAIT_TIMEOUT_MS): V2AdmissionState =
        withContext(Dispatchers.IO) {
            require(purpose == "download" || purpose == "upload") { "Transfer purpose is unsupported." }
            require(timeoutMs in 1..QUEUE_WAIT_TIMEOUT_MS) { "Queue wait must not exceed the ten-minute protocol budget." }
            val api = requireHealthyApi()
            val bearer = studentBearer()
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            var state = parseAdmission(api.queueStudentTransfer(bearer, purpose))
            while (state.queueState != "active") {
                if (SystemClock.elapsedRealtime() >= deadline) {
                    throw IllegalStateException(
                        "No transfer slot became available within ten minutes. Your queue request is retained; reconnect and check again, or leave the queue.",
                    )
                }
                delay(minOf(1_000L, deadline - SystemClock.elapsedRealtime()))
                state = parseAdmission(requireHealthyApi().studentAdmission(bearer))
            }
            state
        }

    suspend fun cancelTransfer(): V2AdmissionState = withContext(Dispatchers.IO) {
        parseAdmission(requireHealthyApi().cancelStudentTransfer(studentBearer()))
    }

    suspend fun markReady(run: V2RunState, rulesAccepted: Boolean, compatible: Boolean) =
        withContext(Dispatchers.IO) {
            require(rulesAccepted && compatible) { "Acknowledge the rules and device compatibility first." }
            requireHealthyApi().markStudentReady(
                studentBearer(), run.runId, run.rulesVersion, run.startAtMs, run.deadlineAtMs,
                rulesAccepted = true, compatible = true,
            )
            Unit
        }

    suspend fun studentRunState(): V2RunState = withContext(Dispatchers.IO) {
        parseRun(requireHealthyApi().runState(token = null, studentBearer = studentBearer()))
    }

    /** Student submission upload. The controller releases the lease when the package is committed. */
    suspend fun uploadSubmission(
        submissionId: String,
        bytes: ByteArray,
        runId: String,
    ): V2PackageReceipt = withContext(Dispatchers.IO) {
        val api = requireHealthyApi()
        val limit = requireHealthyStorage(api.capabilities()).submissionMaxBytes
        require(bytes.isNotEmpty() && bytes.size <= limit) { "Submission package must be 1..$limit bytes." }
        transmit(api, studentBearer(), "submission", submissionId, bytes) {
            put("runId", runId)
        }
    }

    suspend fun confirmSubmissionDelivery(submissionId: String, crc32: String): V2PackageReceipt =
        withContext(Dispatchers.IO) {
            receipt(requireHealthyApi().confirmSubmissionDelivery(teacherToken(), submissionId, crc32)).also {
                require(it.state == "delivered") { "The controller did not record delivery." }
            }
        }

    suspend fun acknowledgeSubmission(submissionId: String, crc32: String): V2PackageReceipt =
        withContext(Dispatchers.IO) {
            receipt(requireHealthyApi().acknowledgeSubmission(teacherToken(), submissionId, crc32)).also {
                require(it.state == "acknowledged") { "The controller did not record the final receipt." }
            }
        }

    // Volatile phone-to-phone relay. Unlike package transfer, these methods
    // never call the controller's persistent package endpoints.
    suspend fun requestRelayActivity(runId: String, activityId: String): JSONObject =
        withContext(Dispatchers.IO) {
            api().requestRelayActivity(studentBearer(), runId, activityId)
        }

    suspend fun listRelayActivityRequests(): List<JSONObject> = withContext(Dispatchers.IO) {
        requireApi().listRelayActivityRequests(teacherToken())
            .optJSONArray("requests").objectsOrEmpty().take(MAX_RELAY_BATCH)
    }

    suspend fun sendRelayActivity(
        transferId: String,
        activityId: String,
        runId: String,
        bytes: ByteArray,
    ): String = withContext(Dispatchers.IO) {
        requireRelaySize(bytes.size, MAX_RELAY_ACTIVITY_BYTES)
        val api = requireApi()
        val crc = crc32Hex(bytes)
        var progress = relayRetry {
            api.putRelayActivityManifest(
            teacherToken(), transferId, activityId, runId, RELAY_VERSION, bytes.size, crc,
            )
        }
        var next = progress.optInt("nextChunk", 0).coerceIn(0, relayChunkCount(bytes.size))
        while (next < relayChunkCount(bytes.size)) {
            currentCoroutineContext().ensureActive()
            val start = next * RELAY_CHUNK_BYTES
            progress = relayRetry {
                api.putRelayActivityChunk(
                    teacherToken(), transferId, next,
                    bytes.copyOfRange(start, minOf(start + RELAY_CHUNK_BYTES, bytes.size)),
                )
            }
            val reported = progress.optInt("nextChunk", -1)
            next = if (reported > next) reported.coerceAtMost(relayChunkCount(bytes.size)) else next + 1
        }
        val result = relayRetry { api.finishRelayActivity(teacherToken(), transferId) }
        val returnedCrc = result.optString("crc32", crc)
        require(returnedCrc == crc) { "The relay rejected the activity checksum." }
        crc
    }

    suspend fun relayActivityManifest(transferId: String): JSONObject = withContext(Dispatchers.IO) {
        relayRetry { requireApi().getRelayActivityManifest(studentBearer(), transferId) }
    }

    suspend fun relayActivityChunk(transferId: String, index: Int): ByteArray = withContext(Dispatchers.IO) {
        relayRetry { requireApi().getRelayActivityChunk(studentBearer(), transferId, index) }
    }

    suspend fun acknowledgeRelayActivityChunk(transferId: String, index: Int) = withContext(Dispatchers.IO) {
        requireApi().acknowledgeRelayActivityChunk(studentBearer(), transferId, index)
        Unit
    }

    suspend fun completeRelayActivity(transferId: String, crc32: String) = withContext(Dispatchers.IO) {
        relayRetry { requireApi().completeRelayActivity(studentBearer(), transferId, crc32) }
        Unit
    }

    suspend fun uploadRelaySubmission(
        submissionId: String,
        runId: String,
        bytes: ByteArray,
    ): String = withContext(Dispatchers.IO) {
        requireRelaySize(bytes.size, MAX_RELAY_SUBMISSION_BYTES)
        val api = requireApi()
        val bearer = studentBearer()
        val crc = crc32Hex(bytes)
        var progress = relayRetry {
            api.putRelaySubmissionManifest(
                bearer, submissionId, runId, RELAY_VERSION, bytes.size, crc,
            )
        }
        var next = progress.optInt("nextChunk", 0).coerceIn(0, relayChunkCount(bytes.size))
        while (next < relayChunkCount(bytes.size)) {
            currentCoroutineContext().ensureActive()
            val start = next * RELAY_CHUNK_BYTES
            progress = relayRetry {
                api.putRelaySubmissionChunk(
                    bearer, submissionId, next,
                    bytes.copyOfRange(start, minOf(start + RELAY_CHUNK_BYTES, bytes.size)),
                )
            }
            val reported = progress.optInt("nextChunk", -1)
            next = if (reported > next) reported.coerceAtMost(relayChunkCount(bytes.size)) else next + 1
        }
        val result = relayRetry { api.finishRelaySubmission(bearer, submissionId) }
        require(result.optString("crc32", crc) == crc) { "The relay rejected the submission checksum." }
        crc
    }

    suspend fun relaySubmissionReceipt(submissionId: String): JSONObject = withContext(Dispatchers.IO) {
        requireApi().getRelaySubmissionReceipt(studentBearer(), submissionId)
    }

    suspend fun listRelaySubmissions(): List<JSONObject> = withContext(Dispatchers.IO) {
        requireApi().listRelaySubmissions(teacherToken())
            .optJSONArray("submissions").objectsOrEmpty().take(MAX_RELAY_BATCH)
    }

    suspend fun relaySubmissionManifest(submissionId: String): JSONObject = withContext(Dispatchers.IO) {
        requireApi().getRelaySubmissionManifest(teacherToken(), submissionId)
    }

    suspend fun relaySubmissionChunk(submissionId: String, index: Int): ByteArray =
        withContext(Dispatchers.IO) {
            relayRetry { requireApi().getRelaySubmissionChunk(teacherToken(), submissionId, index) }
        }

    suspend fun acknowledgeRelaySubmissionChunk(submissionId: String, index: Int) =
        withContext(Dispatchers.IO) {
            requireApi().acknowledgeRelaySubmissionChunk(teacherToken(), submissionId, index)
            Unit
        }

    suspend fun confirmRelaySubmissionDelivery(submissionId: String, crc32: String) =
        withContext(Dispatchers.IO) {
            relayRetry {
                requireApi().confirmRelaySubmissionDelivery(teacherToken(), submissionId, crc32)
            }
            Unit
        }

    // ------------------------------------------------------------------ internals

    private suspend fun <T> relayRetry(operation: suspend () -> T): T {
        var lastFailure: Exception? = null
        repeat(RELAY_RETRY_ATTEMPTS) { attempt ->
            currentCoroutineContext().ensureActive()
            try {
                return operation()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: ApiException) {
                val retryable = failure.status == 429 || failure.status >= 500 ||
                    failure.code == "TRANSFER_NOT_READY" ||
                    failure.code == "RELAY_WINDOW_FULL"
                if (!retryable) throw failure
                lastFailure = failure
            } catch (failure: ControllerUnreachable) {
                lastFailure = failure
            }
            if (attempt + 1 < RELAY_RETRY_ATTEMPTS) delay(RELAY_RETRY_INTERVAL_MS)
        }
        throw lastFailure ?: IllegalStateException("The relay did not respond.")
    }

    private fun requireApi(): V2Transport = apiFor(trust())

    private fun api(): V2Transport = requireApi()

    /**
     * Classroom, admission, run, and package calls require a fresh positive
     * storage-health capability. Pairing, sign-out, and teacher diagnostics
     * intentionally use [requireApi] directly.
     */
    private fun requireHealthyApi(): V2Transport {
        val client = requireApi()
        requireHealthyStorage(client.capabilities())
        return client
    }

    private fun requireHealthyStorage(capabilities: HardwareCapabilities): HardwareCapabilities {
        require(capabilities.storageStatus == HardwareStorageStatus.HEALTHY && !capabilities.pairingOnly) {
            when (capabilities.storageStatus) {
                HardwareStorageStatus.HEALTHY ->
                    "The controller is in pairing-only mode. Classroom and transfer actions are unavailable."
                HardwareStorageStatus.UNKNOWN ->
                    "Controller storage health is unknown. Classroom and transfer actions are blocked until it is confirmed healthy."
                HardwareStorageStatus.UNAVAILABLE ->
                    "Controller storage is unavailable. Classroom and transfer actions are blocked."
            }
        }
        return capabilities
    }

    private fun teacherToken(): String = prefs.v2TeacherToken.also {
        require(it.isNotBlank()) { "Pair this device with the classroom hardware first." }
    }

    private fun studentBearer(): String = prefs.v2StudentBearer.also {
        require(it.isNotBlank()) { "Join the classroom first." }
    }

    private suspend fun transmit(
        api: V2Transport,
        token: String,
        kind: String,
        id: String,
        bytes: ByteArray,
        extra: JSONObject.() -> Unit,
    ): V2PackageReceipt {
        val crc = crc32Hex(bytes)
        val manifest = JSONObject()
            .put("version", 1)
            .put("bytes", bytes.size)
            .put("crc32", crc)
            .apply(extra)
        var progress = api.putPackageManifest(token, kind, id, manifest)
        val total = (bytes.size + CHUNK_BYTES - 1) / CHUNK_BYTES
        var next = progress.optInt("nextChunk", 0).coerceIn(0, total)
        while (next < total) {
            currentCoroutineContext().ensureActive()
            val offset = next * CHUNK_BYTES
            val end = minOf(offset + CHUNK_BYTES, bytes.size)
            progress = api.putPackageChunk(token, kind, id, next, bytes.copyOfRange(offset, end))
            val reported = progress.optInt("nextChunk", -1)
            next = if (reported > next) reported else next + 1
        }
        var final = progress
        val deadline = SystemClock.elapsedRealtime() + COMMIT_TIMEOUT_MS
        var attempt = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            currentCoroutineContext().ensureActive()
            try {
                final = api.commitPackage(token, kind, id)
            } catch (failure: HardwareApiError) {
                if (failure.status != 503 && failure.code != "BUSY" && failure.code != "SERVICE_STOPPING") throw failure
                attempt++
                delay(commitBackoff(attempt))
                continue
            } catch (failure: ControllerUnreachable) {
                attempt++
                delay(commitBackoff(attempt))
                continue
            }
            if (final.optString("state") != "verifying") break
            attempt++
            delay(commitBackoff(attempt))
        }
        val parsed = receipt(final)
        require(parsed.state == "persisted") {
            "The controller did not persist the package (state ${parsed.state})."
        }
        check(parsed.crc32 == crc) { "The controller stored a different checksum." }
        return parsed
    }

    private fun fetchBytes(
        api: V2Transport,
        bearer: String,
        kind: String,
        id: String,
        manifest: V2PackageReceipt,
    ): ByteArray {
        val output = ByteArrayOutputStream(manifest.bytes)
        for (index in 0 until manifest.chunks) {
            output.write(api.getPackageChunk(bearer, kind, id, index))
        }
        val bytes = output.toByteArray()
        require(bytes.size == manifest.bytes) { "The controller returned an incomplete package." }
        require(crc32Hex(bytes) == manifest.crc32) { "The downloaded package failed checksum verification." }
        return bytes
    }

    private fun commitBackoff(attempt: Int): Long =
        minOf(COMMIT_MAX_BACKOFF_MS, COMMIT_INITIAL_BACKOFF_MS * (1L shl attempt.coerceAtMost(4)))

    private fun relayChunkCount(bytes: Int): Int = (bytes + RELAY_CHUNK_BYTES - 1) / RELAY_CHUNK_BYTES

    private fun requireRelaySize(bytes: Int, maximum: Int) {
        require(bytes in 1..maximum) { "Relay package size must be between 1 and $maximum bytes." }
        require(relayChunkCount(bytes) <= MAX_RELAY_CHUNKS) {
            "Relay package has too many chunks for the volatile transfer window."
        }
    }

    private fun parseClassroomState(json: JSONObject): V2ClassroomState {
        val classrooms = json.optJSONArray("classrooms").objectsOrEmpty().map {
            V2Classroom(it.optString("classroomId"), it.optString("name"), it.optString("classroomCode"))
        }
        val reviews = json.optJSONArray("reviews").objectsOrEmpty().map {
            V2Review(
                profileId = it.optString("profileId"),
                installationId = it.optString("installationId"),
                studentNumber = it.optString("studentNumber"),
                reason = it.optString("reason"),
            )
        }
        val members = json.optJSONArray("members").objectsOrEmpty().map {
            V2Member(
                profileId = it.optString("profileId"),
                installationId = it.optString("installationId"),
                studentNumber = it.optString("studentNumber"),
                revoked = it.optBoolean("revoked"),
            )
        }
        return V2ClassroomState(
            activeId = json.optString("classroomId"),
            activeCode = json.optString("classroomCode"),
            enrollmentOpen = json.optBoolean("enrollmentOpen"),
            autoApprove = json.optBoolean("autoApprove", true),
            participants = json.optInt("participants"),
            activeSlots = json.optInt("active"),
            waiting = json.optInt("waiting"),
            pending = json.optInt("pending"),
            classrooms = classrooms,
            reviews = reviews,
            members = members,
        )
    }

    private fun parseAdmission(json: JSONObject): V2AdmissionState = V2AdmissionState(
        classroomId = json.optString("classroomId"),
        classroomCode = json.optString("classroomCode"),
        profileId = json.optString("profileId"),
        admission = json.optString("admission", "pending"),
        queueState = json.optString("queueState", "none"),
        purpose = json.optString("purpose"),
        position = json.optInt("position"),
        reason = json.optString("reason"),
    )

    private fun parseRun(json: JSONObject): V2RunState = V2RunState(
        runId = json.optString("runId"),
        classroomId = json.optString("classroomId"),
        activityId = json.optString("activityId"),
        startAtMs = json.optLong("startAtMs"),
        deadlineAtMs = json.optLong("deadlineAtMs"),
        rulesVersion = json.optInt("rulesVersion"),
        complete = json.optBoolean("complete"),
        ready = json.optJSONArray("ready")?.length() ?: json.optInt("ready"),
        phase = json.optString("phase"),
        revision = json.optLong("revision", 0L).coerceAtLeast(0L),
    ).let(::retainNewestRunSnapshot)

    private fun retainNewestRunSnapshot(incoming: V2RunState): V2RunState {
        if (incoming.runId.isBlank()) return incoming
        synchronized(runSnapshotsLock) {
            val current = runSnapshots[incoming.runId]
            if (current != null && current.revision > incoming.revision) return current
            runSnapshots[incoming.runId] = incoming
            // Archive history is bounded by firmware. Bound the in-memory cache
            // as well, without evicting the most recently observed run.
            while (runSnapshots.size > MAX_CACHED_RUN_SNAPSHOTS) {
                val oldest = runSnapshots.keys.firstOrNull() ?: break
                if (oldest == incoming.runId) break
                runSnapshots.remove(oldest)
            }
            return incoming
        }
    }

    private fun receipt(json: JSONObject): V2PackageReceipt = V2PackageReceipt(
        id = json.optString("id"),
        bytes = json.optInt("bytes"),
        crc32 = json.optString("crc32"),
        chunks = json.optInt("chunks"),
        nextChunk = json.optInt("nextChunk"),
        verifiedChunks = json.optInt("verifiedChunks"),
        state = json.optString("state"),
        downloadAcknowledged = json.optBoolean("downloadAcknowledged"),
    )

    companion object {
        const val CHUNK_BYTES = 2048
        const val QUEUE_WAIT_TIMEOUT_MS = 10 * 60 * 1_000L
        const val RELAY_CHUNK_BYTES = 2048
        const val MAX_RELAY_ACTIVITY_BYTES = 512 * 1024
        const val MAX_RELAY_SUBMISSION_BYTES = 512 * 1024
        const val RELAY_VERSION = 1
        const val MAX_RELAY_BATCH = 15
        private const val MAX_RELAY_CHUNKS = 256
        private const val MAX_CACHED_RUN_SNAPSHOTS = 64
        private const val RELAY_RETRY_ATTEMPTS = 120
        private const val RELAY_RETRY_INTERVAL_MS = 500L
        private const val COMMIT_TIMEOUT_MS = 5 * 60 * 1_000L
        private const val COMMIT_INITIAL_BACKOFF_MS = 250L
        private const val COMMIT_MAX_BACKOFF_MS = 4_000L
        private val random = SecureRandom()

        /** Firmware identifiers are 1..32 characters of [A-Za-z0-9_-]. */
        fun profileIdentifier(localProfileId: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(localProfileId.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(Locale.ROOT, it) }
                .take(32)

        fun newIdentifier(prefix: String): String {
            val bytes = ByteArray(6).also(random::nextBytes)
            return prefix + bytes.joinToString("") { "%02x".format(Locale.ROOT, it) }
        }

        fun crc32Hex(bytes: ByteArray): String = CRC32().apply { update(bytes) }
            .value.toString(16).padStart(8, '0')
    }
}

private fun JSONArray?.objectsOrEmpty(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
