package com.sntch.app.data

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.ProtocolException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

enum class ControllerConnectionStage {
    WIFI,
    REACHABILITY,
    HTTPS,
    TLS,
    IDENTITY,
    AUTHENTICATION,
    CONNECTED,
}

internal class ControllerConnectionException(
    val stage: ControllerConnectionStage,
    cause: Throwable? = null,
) : ControllerUnreachable(
    when (stage) {
        ControllerConnectionStage.WIFI -> "The approved controller Wi-Fi route is not available."
        ControllerConnectionStage.REACHABILITY -> "The controller could not be reached over Wi-Fi."
        ControllerConnectionStage.HTTPS -> "The controller did not return a valid HTTPS response."
        ControllerConnectionStage.TLS -> "The controller's secure connection could not be verified."
        ControllerConnectionStage.IDENTITY -> "The controller's hardware identity or protocol could not be verified."
        ControllerConnectionStage.AUTHENTICATION -> "The controller session could not be verified."
        ControllerConnectionStage.CONNECTED -> "The verified controller connection did not complete."
    },
) {
    // Preserve exception types for diagnostics without retaining peer-supplied messages.
    val causeTypes: List<String> = cause?.connectionCauses()
        ?.map { it.javaClass.simpleName.ifEmpty { it.javaClass.name } }
        ?.toList()
        .orEmpty()
}

private fun Throwable.connectionCauses(): Sequence<Throwable> =
    generateSequence(this) { it.cause }.take(8)

/** Public, operator-provisioned controller identity. Never construct this from the QR alone. */
data class ControllerTrust(
    val hardwareId: String,
    val address: String,
    val certificateSha256: String,
    val certificatePem: String,
) {
    val origin: String = "https://$address"
    val pinBytes: ByteArray

    init {
        require(hardwareId.matches(Regex("[A-Za-z0-9_-]{1,32}"))) { "Invalid hardware ID in trust record." }
        require(isIpv4(address)) { "Trust record address must be an IPv4 literal." }
        require(certificateSha256.matches(Regex("[0-9a-f]{64}"))) { "Invalid SHA-256 fingerprint." }
        val leaf = parseCertificate(certificatePem)
        require(sha256(leaf.encoded) == certificateSha256) { "Trust certificate fingerprint does not match the trust record." }
        require(leaf.subjectAlternativeNames.orEmpty().any { san ->
            san.size >= 2 && san[0] == 7 && san[1].toString() == address
        }) { "Trust certificate does not contain the expected IP address." }
        require(leaf.hasControllerIdentity(hardwareId)) {
            "Controller is untrusted or unregistered: certificate identity does not match the trust record."
        }
        leaf.checkValidity()
        pinBytes = certificateSha256.hexBytes()
    }

    companion object {
        fun parse(json: JSONObject, certificatePem: String): ControllerTrust {
            require(json.optInt("version", -1) == 1) { "Unsupported controller trust record." }
            return ControllerTrust(
                hardwareId = json.optString("hardwareId"),
                address = json.optString("address"),
                certificateSha256 = json.optString("certificateSha256").lowercase(Locale.ROOT),
                certificatePem = certificatePem,
            )
        }

        private fun isIpv4(value: String): Boolean {
            val parts = value.split('.')
            if (parts.size != 4) return false
            return parts.all { part ->
                part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                    part.toIntOrNull()?.let { it in 0..255 } == true
            }
        }

        private fun parseCertificate(pem: String): X509Certificate {
            val bytes = pem.toByteArray(Charsets.US_ASCII)
            return CertificateFactory.getInstance("X.509")
                .generateCertificate(bytes.inputStream()) as X509Certificate
        }

        private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
            .digest(bytes).joinToString("") { "%02x".format(Locale.ROOT, it) }

        private fun String.hexBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}

private fun X509Certificate.hasControllerIdentity(hardwareId: String): Boolean {
    val uriSans = subjectAlternativeNames.orEmpty()
        .filter { san -> san.size >= 2 && san[0] == 6 }
        .map { san -> san[1].toString() }
    return uriSans == listOf("urn:sntch:controller:$hardwareId")
}

enum class HardwareStorageStatus {
    HEALTHY,
    UNKNOWN,
    UNAVAILABLE,
}

data class HardwareCapabilities(
    val hardwareId: String,
    val protocol: Int,
    val recovery: String,
    val phase: String,
    /** Physical AP ceiling; separate from the concurrent student transfer leases. */
    val wifiAssociationLimit: Int = MAX_WIFI_ASSOCIATIONS,
    val participants: Int,
    val studentSlots: Int,
    val waitingSlots: Int,
    val chunkBytes: Int,
    val activityMaxBytes: Int,
    val submissionMaxBytes: Int,
    val bleEnrollment: Boolean,
    val teacherAssociationReserved: Boolean,
    val storageHealthy: Boolean?,
    val pairingOnly: Boolean = false,
) {
    /** Preserve the wire-level nullable value while making its three meanings explicit to callers. */
    val storageStatus: HardwareStorageStatus
        get() = when (storageHealthy) {
            true -> HardwareStorageStatus.HEALTHY
            false -> HardwareStorageStatus.UNAVAILABLE
            null -> HardwareStorageStatus.UNKNOWN
        }

    /** Storage is mandatory for class/run operations; firmware's extension flag is advisory only. */
    val pairingOnlyMode: Boolean get() = storageHealthy != true || pairingOnly

    companion object {
        const val MAX_WIFI_ASSOCIATIONS = 6

        fun parse(json: JSONObject, expectedHardwareId: String? = null): HardwareCapabilities {
            require(json.optBoolean("ok")) { "Controller did not accept the capabilities request." }
            val storageHealthy = if (
                json.has("storageHealthy") && !json.isNull("storageHealthy") &&
                json.get("storageHealthy") is Boolean
            ) json.getBoolean("storageHealthy") else null
            val protocol = json.optInt("protocol", -1)
            require(protocol == 2) { "Controller protocol v2 is required." }
            val id = json.optString("hardwareId")
            require(id.matches(Regex("[A-Za-z0-9_-]{1,32}"))) { "Controller returned an invalid hardware ID." }
            require(expectedHardwareId == null || id == expectedHardwareId) {
                "Controller is untrusted or unregistered: connected device does not match the provisioned hardware ID."
            }
            val recovery = json.optString("recovery")
            require(recovery in setOf("idle", "active", "pending", "expired", "storageError")) {
                "Controller returned an unknown recovery state."
            }
            val phase = json.optString("phase")
            require(phase in setOf("none", "distribution", "answering", "submission", "complete")) {
                "Controller returned an unknown run phase."
            }
            require(json.optInt("participants", -1) == 15) { "Unexpected participant limit." }
            require(json.optInt("studentSlots", -1) == 5) { "Unexpected transfer lease limit." }
            require(json.optInt("waitingSlots", -1) == 10) { "Unexpected waiting queue limit." }
            require(json.optInt("chunkBytes", -1) == 2048) { "Unexpected chunk size limit." }
            require(json.optInt("activityMaxBytes", -1) == 524288) { "Unexpected activity package limit." }
            require(json.optInt("submissionMaxBytes", -1) == 65536) { "Unexpected submission package limit." }
            require(!json.optBoolean("bleEnrollment", true)) { "BLE enrollment is unsupported by this controller." }
            require(!json.optBoolean("teacherAssociationReserved", true)) {
                "This controller does not reserve a Wi-Fi association for the teacher."
            }
            return HardwareCapabilities(
                hardwareId = id,
                protocol = protocol,
                recovery = recovery,
                phase = phase,
                wifiAssociationLimit = MAX_WIFI_ASSOCIATIONS,
                participants = 15,
                studentSlots = 5,
                waitingSlots = 10,
                chunkBytes = 2048,
                activityMaxBytes = 524288,
                submissionMaxBytes = 65536,
                bleEnrollment = false,
                teacherAssociationReserved = false,
                storageHealthy = storageHealthy,
                pairingOnly = json.optBoolean("pairingOnly"),
            )
        }
    }
}

data class TeacherPairingResult(val token: String, val profileId: String, val expiresInMs: Long)

data class HardwareApiError(val code: String, override val message: String, val status: Int) : Exception(message)

/** Explicit v2 teacher authorization denial, as distinct from pairing or transport errors. */
internal fun HardwareApiError.rejectsTeacherSession(): Boolean = status == 401 && code == "AUTH_REQUIRED"

internal const val HARDWARE_PAIRING_PIN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

internal fun isValidHardwarePairingPin(pin: String): Boolean =
    pin.length == 8 && pin.all { it in HARDWARE_PAIRING_PIN_ALPHABET }

/**
 * HTTPS v2 adapter. Each request uses the provisioned leaf certificate and default platform
 * hostname verification. The API also checks the expected hardware identity before sending
 * credentials. Requests are capped at three concurrent sockets to match the firmware.
 */
class HardwareV2Api(private val trust: ControllerTrust) : V2Transport {
    private val sslContext: SSLContext = pinnedContext(trust)

    override fun capabilities(): HardwareCapabilities = verifiedCapabilities()

    /** Reports progress for the public, credential-free connection probe. */
    internal fun capabilities(onStage: (ControllerConnectionStage) -> Unit): HardwareCapabilities =
        verifiedCapabilities(onStage)

    private fun verifiedCapabilities(onStage: ((ControllerConnectionStage) -> Unit)? = null): HardwareCapabilities {
        val response = request("GET", "/capabilities", null, onStage = onStage)
        onStage?.invoke(ControllerConnectionStage.IDENTITY)
        return try {
            HardwareCapabilities.parse(response, trust.hardwareId)
        } catch (failure: IllegalArgumentException) {
            throw ControllerConnectionException(ControllerConnectionStage.IDENTITY, failure)
        }
    }

    override fun pairTeacher(
        pin: String?,
        invitation: String?,
        profileId: String,
        installationId: String,
        installationKey: String,
    ): TeacherPairingResult {
        verifyIdentityBeforeCredentials()
        require((pin == null) == (invitation == null)) {
            "First pairing requires the current Wi-Fi PIN and invitation."
        }
        requireHardwareId(profileId, "profile ID")
        requireHardwareId(installationId, "installation ID")
        require(installationKey.matches(Regex("[0-9a-f]{64}"))) { "Installation key must be 256-bit lowercase hex." }
        val body = JSONObject()
            .put("profileId", profileId)
            .put("installationId", installationId)
            .put("installationKey", installationKey)
        if (pin != null) {
            require(isValidHardwarePairingPin(pin)) {
                "Wi-Fi PIN must contain exactly eight characters from $HARDWARE_PAIRING_PIN_ALPHABET."
            }
            body.put("pin", pin)
        }
        if (invitation != null) {
            require(invitation.matches(Regex("[0-9a-f]{16}"))) { "Invitation is invalid." }
            body.put("invitation", invitation)
        }
        val response = try {
            request("POST", "/pair", body)
        } catch (failure: HardwareApiError) {
            if (failure.code != "PAIR_DENIED") throw failure
            throw HardwareApiError(
                failure.code,
                "Teacher pairing was rejected. Scan the current CONTROL QR and check the Wi-Fi PIN.",
                failure.status,
            )
        }
        val token = response.optString("teacherToken")
        val returnedProfile = response.optString("profileId")
        val expiry = response.optLong("expiresInMs", -1)
        require(token.matches(Regex("[0-9a-f]{64}"))) { "Controller returned an invalid teacher token." }
        require(returnedProfile == profileId) { "Controller paired a different teacher profile." }
        require(expiry in 1..900_000) { "Controller returned an invalid session expiry." }
        return TeacherPairingResult(token, returnedProfile, expiry)
    }

    override fun teacherState(token: String): JSONObject = teacherGet("/state", token)
    fun teacherEvents(token: String): JSONArray = teacherGet("/events", token).optJSONArray("events") ?: JSONArray()

    override fun heartbeat(token: String, teacherTimeMs: Long): JSONObject = teacherPost(
        "/heartbeat", token, JSONObject().put("teacherTimeMs", teacherTimeMs).put("timeVerified", true),
    )

    override fun recover(token: String, teacherTimeMs: Long, timeVerified: Boolean): JSONObject = teacherPost(
        "/recover", token,
        JSONObject().put("teacherTimeMs", teacherTimeMs).put("timeVerified", timeVerified),
    )

    override fun logout(token: String) { teacherPost("/logout", token, JSONObject()) }

    fun adminState(key: String): JSONObject = adminGet("/admin/state", key)
    fun adminEvents(key: String): JSONArray = adminGet("/admin/events", key).optJSONArray("events") ?: JSONArray()
    fun adminRestart(key: String) { adminPost("/admin/restart", key) }
    fun adminShutdown(key: String) { adminPost("/admin/shutdown", key) }

    override fun classrooms(token: String): JSONObject = teacherGet("/classroom", token)
    override fun createClassroom(token: String, classroomId: String, name: String): JSONObject = teacherPost(
        "/classroom", token, JSONObject().put("classroomId", classroomId).put("name", name),
    )
    override fun openClassroom(token: String, classroomId: String): JSONObject = teacherPost(
        "/classroom/open", token, JSONObject().put("classroomId", classroomId),
    )
    override fun setEnrollmentPolicy(token: String, enrollmentOpen: Boolean?, autoApprove: Boolean?): JSONObject {
        val body = JSONObject()
        enrollmentOpen?.let { body.put("enrollmentOpen", it) }
        autoApprove?.let { body.put("autoApprove", it) }
        require(body.length() > 0) { "Set at least one classroom policy." }
        return teacherPost("/classroom/policy", token, body)
    }
    override fun rotateClassroomCode(token: String): JSONObject = teacherPost("/classroom/rotate-code", token, JSONObject())
    override fun grantStudent(token: String, profileId: String, installationId: String, studentNumber: String): JSONObject =
        teacherPost(
            "/classroom/grant", token,
            JSONObject().put("profileId", profileId).put("installationId", installationId)
                .put("studentNumber", studentNumber),
        )
    override fun reviewStudent(token: String, profileId: String, installationId: String, approve: Boolean): JSONObject =
        teacherPost(
            "/classroom/review", token,
            JSONObject().put("profileId", profileId).put("installationId", installationId).put("approve", approve),
        )
    override fun revokeStudent(token: String, profileId: String): JSONObject =
        teacherPost("/classroom/revoke", token, JSONObject().put("profileId", profileId))

    override fun joinAdmission(grant: String, classroomId: String, profileId: String, installationId: String): JSONObject {
        requireBearer(grant)
        verifyIdentityBeforeCredentials()
        return request(
            "POST", "/admission/join",
            JSONObject().put("classroomId", classroomId).put("profileId", profileId).put("installationId", installationId),
            grant,
        )
    }

    override fun studentAdmission(studentBearer: String): JSONObject = studentGet("/admission", studentBearer)
    override fun queueStudentTransfer(studentBearer: String, purpose: String): JSONObject {
        require(purpose == "download" || purpose == "upload") { "Transfer purpose must be download or upload." }
        return studentPost("/admission/queue", studentBearer, JSONObject().put("purpose", purpose))
    }
    override fun cancelStudentTransfer(studentBearer: String): JSONObject =
        studentPost("/admission/cancel", studentBearer, JSONObject())

    override fun configureRun(
        token: String,
        runId: String,
        activityId: String,
        startAtMs: Long,
        deadlineAtMs: Long,
        rulesVersion: Int,
    ): JSONObject = teacherPut(
        "/run", token,
        JSONObject().put("runId", runId).put("activityId", activityId)
            .put("startAtMs", startAtMs).put("deadlineAtMs", deadlineAtMs).put("rulesVersion", rulesVersion),
    )

    override fun runState(token: String?, studentBearer: String?): JSONObject {
        require((token == null) xor (studentBearer == null)) { "Provide exactly one run credential." }
        return if (token != null) teacherGet("/run", token) else studentGet("/run", studentBearer!!)
    }

    override fun markStudentReady(
        studentBearer: String,
        runId: String,
        rulesVersion: Int,
        startAtMs: Long,
        deadlineAtMs: Long,
        rulesAccepted: Boolean,
        compatible: Boolean,
    ): JSONObject = studentPost(
        "/run/ready", studentBearer,
        JSONObject().put("runId", runId).put("rulesVersion", rulesVersion)
            .put("startAtMs", startAtMs).put("deadlineAtMs", deadlineAtMs)
            .put("rulesAccepted", rulesAccepted).put("compatible", compatible),
    )

    override fun completeRun(token: String, runId: String): JSONObject =
        teacherPost("/run/complete", token, JSONObject().put("runId", runId))

    override fun listSubmissions(token: String): JSONObject = teacherGet("/packages/submission", token)

    override fun listArchivedRuns(token: String): JSONObject = teacherGet("/archive", token)

    override fun listArchivedSubmissions(token: String, classroomId: String, runId: String): JSONObject =
        teacherGet("/archive/${pathId(classroomId, 32)}/${pathId(runId, 32)}/packages/submission", token)

    override fun getArchivedSubmissionRecord(
        token: String,
        classroomId: String,
        runId: String,
        id: String,
        record: String,
    ): JSONObject {
        require(record == "manifest" || record == "receipt") { "Archive record is unsupported." }
        return teacherGet(
            "/archive/${pathId(classroomId, 32)}/${pathId(runId, 32)}/packages/submission/${pathId(id)}/$record",
            token,
        )
    }

    override fun getArchivedSubmissionChunk(
        token: String,
        classroomId: String,
        runId: String,
        id: String,
        index: Int,
    ): ByteArray {
        require(index in 0..255) { "Package chunk index is out of range." }
        val path = "/archive/${pathId(classroomId, 32)}/${pathId(runId, 32)}/packages/submission/${pathId(id)}/chunk/$index"
        val result = teacherGet(path, token)
        require(result.optInt("index", -1) == index) { "Controller returned the wrong package chunk." }
        val bytes = result.optString("data").decodeLowerHex()
        require(bytes.size <= 2048 && crc32Hex(bytes) == result.optString("crc32")) {
            "Package chunk failed integrity verification."
        }
        return bytes
    }

    override fun reconcileArchivedSubmission(
        token: String,
        classroomId: String,
        runId: String,
        id: String,
        action: String,
        crc32: String,
    ): JSONObject {
        require(action == "delivery" || action == "ack") { "Archive reconciliation action is unsupported." }
        val path = "/archive/${pathId(classroomId, 32)}/${pathId(runId, 32)}/packages/submission/${pathId(id)}/$action"
        return teacherPost(path, token, JSONObject().put("crc32", validCrc(crc32)))
    }

    override fun putPackageManifest(token: String, kind: String, id: String, manifest: JSONObject): JSONObject {
        requirePackageKind(kind, id)
        return packageRequest("PUT", "/packages/$kind/$id/manifest", token, manifest)
    }

    override fun getPackageManifest(token: String, kind: String, id: String): JSONObject {
        requirePackageKind(kind, id)
        return packageRequest("GET", "/packages/$kind/$id/manifest", token, null)
    }

    override fun putPackageChunk(token: String, kind: String, id: String, index: Int, data: ByteArray): JSONObject {
        requirePackageKind(kind, id)
        require(index in 0..255) { "Package chunk index is out of range." }
        require(data.size <= 2048) { "Package chunk exceeds the controller limit." }
        return packageRequest(
            "PUT", "/packages/$kind/$id/chunk/$index", token,
            JSONObject().put("data", data.joinToString("") { "%02x".format(Locale.ROOT, it) }),
        )
    }

    override fun getPackageChunk(token: String, kind: String, id: String, index: Int): ByteArray {
        requirePackageKind(kind, id)
        require(index in 0..255) { "Package chunk index is out of range." }
        val result = packageRequest("GET", "/packages/$kind/$id/chunk/$index", token, null)
        require(result.optInt("index", -1) == index) { "Controller returned the wrong package chunk." }
        val bytes = result.optString("data").decodeLowerHex()
        require(bytes.size <= 2048 && crc32Hex(bytes) == result.optString("crc32")) {
            "Package chunk failed integrity verification."
        }
        return bytes
    }

    override fun commitPackage(token: String, kind: String, id: String): JSONObject {
        requirePackageKind(kind, id)
        return packageRequest("POST", "/packages/$kind/$id/commit", token, JSONObject())
    }

    override fun packageReceipt(token: String, kind: String, id: String): JSONObject {
        requirePackageKind(kind, id)
        return packageRequest("GET", "/packages/$kind/$id/receipt", token, null)
    }

    override fun acknowledgeActivity(token: String, id: String, crc32: String): JSONObject = packageRequest(
        "POST", "/packages/activity/$id/ack", token,
        JSONObject().put("crc32", validCrc(crc32)),
    )

    override fun confirmSubmissionDelivery(token: String, id: String, crc32: String): JSONObject = packageRequest(
        "POST", "/packages/submission/$id/delivery", token,
        JSONObject().put("crc32", validCrc(crc32)),
    )

    override fun acknowledgeSubmission(token: String, id: String, crc32: String): JSONObject = packageRequest(
        "POST", "/packages/submission/$id/ack", token,
        JSONObject().put("crc32", validCrc(crc32)),
    )

    /*
     * Volatile relay API. Success objects are the normal {ok:true,...} envelope;
     * list endpoints are expected to return `requests` / `submissions` arrays,
     * manifests expose activityId/runId/version/bytes/crc32, receipts expose
     * id/runId/version/bytes/crc32, and chunk reads expose index/data/crc32.
     */
    override fun requestRelayActivity(studentBearer: String, runId: String, activityId: String): JSONObject {
        val body = JSONObject()
            .put("runId", pathId(runId))
            .put("activityId", pathId(activityId))
        return studentPost("/relay/activity/request", studentBearer, body)
    }

    override fun listRelayActivityRequests(token: String): JSONObject =
        teacherGet("/relay/activity/requests", token)

    override fun putRelayActivityManifest(
        token: String,
        transferId: String,
        activityId: String,
        runId: String,
        version: Int,
        bytes: Int,
        crc32: String,
    ): JSONObject {
        requireRelayManifest(version, bytes, MAX_RELAY_ACTIVITY_BYTES)
        val body = JSONObject()
            .put("activityId", pathId(activityId))
            .put("runId", pathId(runId))
            .put("version", version)
            .put("bytes", bytes)
            .put("crc32", validCrc(crc32))
        return teacherPost("/relay/activity/${pathId(transferId)}/manifest", token, body)
    }

    override fun putRelayActivityChunk(
        token: String, transferId: String, index: Int, data: ByteArray,
    ): JSONObject = teacherPutRelayChunk("/relay/activity/${pathId(transferId)}", token, index, data)

    override fun finishRelayActivity(token: String, transferId: String): JSONObject =
        teacherPost("/relay/activity/${pathId(transferId)}/finish", token, JSONObject())

    override fun getRelayActivityManifest(studentBearer: String, transferId: String): JSONObject =
        studentGet("/relay/activity/${pathId(transferId)}/manifest", studentBearer)

    override fun getRelayActivityChunk(studentBearer: String, transferId: String, index: Int): ByteArray =
        studentRelayChunk("/relay/activity/${pathId(transferId)}", studentBearer, index)

    override fun acknowledgeRelayActivityChunk(
        studentBearer: String, transferId: String, index: Int,
    ): JSONObject = studentPost(
        "/relay/activity/${pathId(transferId)}/ack/${relayIndex(index)}", studentBearer, JSONObject(),
    )

    override fun completeRelayActivity(
        studentBearer: String, transferId: String, crc32: String,
    ): JSONObject = studentPost(
        "/relay/activity/${pathId(transferId)}/complete",
        studentBearer,
        JSONObject().put("crc32", validCrc(crc32)),
    )

    override fun putRelaySubmissionManifest(
        studentBearer: String, id: String, runId: String, version: Int, bytes: Int, crc32: String,
    ): JSONObject {
        requireRelayManifest(version, bytes, MAX_RELAY_SUBMISSION_BYTES)
        val body = JSONObject()
            .put("id", pathId(id))
            .put("runId", pathId(runId))
            .put("version", version)
            .put("bytes", bytes)
            .put("crc32", validCrc(crc32))
        return studentPost("/relay/submission/manifest", studentBearer, body)
    }

    override fun putRelaySubmissionChunk(
        studentBearer: String, id: String, index: Int, data: ByteArray,
    ): JSONObject = studentPutRelayChunk("/relay/submission/${pathId(id)}", studentBearer, index, data)

    override fun finishRelaySubmission(studentBearer: String, id: String): JSONObject =
        studentPost("/relay/submission/${pathId(id)}/finish", studentBearer, JSONObject())

    override fun getRelaySubmissionReceipt(studentBearer: String, id: String): JSONObject =
        studentGet("/relay/submission/${pathId(id)}/receipt", studentBearer)

    override fun listRelaySubmissions(token: String): JSONObject = teacherGet("/relay/submissions", token)

    override fun getRelaySubmissionManifest(token: String, id: String): JSONObject =
        teacherGet("/relay/submission/${pathId(id)}/manifest", token)

    override fun getRelaySubmissionChunk(token: String, id: String, index: Int): ByteArray =
        teacherRelayChunk("/relay/submission/${pathId(id)}", token, index)

    override fun acknowledgeRelaySubmissionChunk(token: String, id: String, index: Int): JSONObject =
        teacherPost(
            "/relay/submission/${pathId(id)}/ack/${relayIndex(index)}", token, JSONObject(),
        )

    override fun confirmRelaySubmissionDelivery(
        token: String, id: String, crc32: String,
    ): JSONObject = teacherPost(
        "/relay/submission/${pathId(id)}/delivery",
        token,
        JSONObject().put("crc32", validCrc(crc32)),
    )

    private fun teacherPutRelayChunk(basePath: String, token: String, index: Int, data: ByteArray): JSONObject {
        requireRelayChunk(data)
        val body = JSONObject()
            .put("data", data.lowerHex())
            .put("crc32", crc32Hex(data))
        return teacherPut("$basePath/chunk/${relayIndex(index)}", token, body)
    }

    private fun studentPutRelayChunk(basePath: String, token: String, index: Int, data: ByteArray): JSONObject {
        requireRelayChunk(data)
        val body = JSONObject()
            .put("data", data.lowerHex())
            .put("crc32", crc32Hex(data))
        return studentPut("$basePath/chunk/${relayIndex(index)}", token, body)
    }

    private fun studentPut(path: String, token: String, body: JSONObject): JSONObject {
        requireBearer(token)
        verifyIdentityBeforeCredentials()
        return request("PUT", path, body, token)
    }

    private fun studentRelayChunk(basePath: String, token: String, index: Int): ByteArray =
        relayChunk(basePath, token, index, ::studentGet)

    private fun teacherRelayChunk(basePath: String, token: String, index: Int): ByteArray =
        relayChunk(basePath, token, index) { path, bearer -> teacherGet(path, bearer) }

    private fun relayChunk(
        basePath: String,
        token: String,
        index: Int,
        get: (String, String) -> JSONObject,
    ): ByteArray {
        val checkedIndex = relayIndex(index)
        val response = get("$basePath/chunk/$checkedIndex", token)
        require(response.optInt("index", -1) == checkedIndex) { "Controller returned the wrong relay chunk." }
        val data = response.optString("data").decodeLowerHex()
        require(data.isNotEmpty() && data.size <= RELAY_CHUNK_BYTES &&
            crc32Hex(data) == response.optString("crc32")) {
            "Relay chunk failed integrity verification."
        }
        return data
    }

    private fun ByteArray.lowerHex(): String =
        joinToString("") { "%02x".format(Locale.ROOT, it) }

    private fun requireRelayChunk(data: ByteArray) {
        require(data.isNotEmpty() && data.size <= RELAY_CHUNK_BYTES) {
            "Relay chunk must contain between 1 and $RELAY_CHUNK_BYTES bytes."
        }
    }

    private fun relayIndex(index: Int): Int {
        require(index in 0..255) { "Relay chunk index is out of range." }
        return index
    }

    private fun requireRelayManifest(version: Int, bytes: Int, maxBytes: Int) {
        require(version > 0) { "Relay package version must be positive." }
        require(bytes in 1..maxBytes) { "Relay package size is out of range." }
    }

    private fun teacherGet(path: String, token: String): JSONObject {
        requireBearer(token)
        verifyIdentityBeforeCredentials()
        return request("GET", path, null, token)
    }

    private fun teacherPost(path: String, token: String, body: JSONObject): JSONObject {
        requireBearer(token)
        verifyIdentityBeforeCredentials()
        return request("POST", path, body, token)
    }

    private fun teacherPut(path: String, token: String, body: JSONObject): JSONObject {
        requireBearer(token)
        verifyIdentityBeforeCredentials()
        return request("PUT", path, body, token)
    }

    private fun studentGet(path: String, token: String): JSONObject {
        requireBearer(token)
        verifyIdentityBeforeCredentials()
        return request("GET", path, null, token)
    }

    private fun studentPost(path: String, token: String, body: JSONObject): JSONObject {
        requireBearer(token)
        verifyIdentityBeforeCredentials()
        return request("POST", path, body, token)
    }

    private fun packageRequest(method: String, path: String, bearer: String, body: JSONObject?): JSONObject {
        requireBearer(bearer)
        verifyIdentityBeforeCredentials()
        return request(method, path, body, bearer)
    }

    private fun requirePackageKind(kind: String, id: String) {
        require(kind == "activity" || kind == "submission") { "Package kind is unsupported." }
        require(id.matches(Regex("[A-Za-z0-9_-]{1,48}"))) { "Package ID is invalid." }
    }

    private fun pathId(value: String, maxLength: Int = 48): String {
        require(value.matches(Regex("[A-Za-z0-9_-]{1,$maxLength}"))) { "Archive identifier is invalid." }
        return value
    }

    private fun validCrc(value: String): String {
        require(value.matches(Regex("[0-9a-f]{8}"))) { "CRC-32 must be eight lowercase hexadecimal digits." }
        return value
    }

    private fun crc32Hex(bytes: ByteArray): String = CRC32().apply { update(bytes) }
        .value.toString(16).padStart(8, '0')

    private fun String.decodeLowerHex(): ByteArray {
        require(length % 2 == 0 && matches(Regex("[0-9a-f]*"))) { "Controller returned malformed hexadecimal chunk data." }
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun adminGet(path: String, key: String): JSONObject {
        requireAdminKey(key)
        verifyIdentityBeforeCredentials()
        return request("GET", path, null, key)
    }

    private fun adminPost(path: String, key: String) {
        requireAdminKey(key)
        verifyIdentityBeforeCredentials()
        request("POST", path, JSONObject(), key)
    }

    private fun verifyIdentityBeforeCredentials() {
        verifiedCapabilities()
    }

    private fun request(
        method: String,
        path: String,
        body: JSONObject?,
        bearer: String? = null,
        onStage: ((ControllerConnectionStage) -> Unit)? = null,
    ): JSONObject {
        require(path.startsWith("/") && !path.startsWith("//") && '?' !in path && !path.endsWith('/')) {
            "Protocol paths must be literal and cannot contain a query or trailing slash."
        }
        val attempt = nextHttpsAttempt.incrementAndGet()
        val startedAt = System.nanoTime()
        var stage = ControllerConnectionStage.HTTPS
        var diagnosticFailureStage: ControllerConnectionStage? = null
        var responseStatus = 0
        var completed = false
        var acquired = false
        var connection: HttpsURLConnection? = null
        // HttpsURLConnection may start TLS on connect(), outputStream, or responseCode.
        // This event marks the client request attempt, not the start of a TLS handshake.
        Log.d("SntchConnection", "event=https_attempt attempt=$attempt outcome=start elapsedMs=0 stage=$stage status=0")
        try {
            acquired = sockets.tryAcquire(10, TimeUnit.SECONDS)
            if (!acquired) {
                throw HardwareApiError("CLIENT_BUSY", "Controller request capacity is busy. Try again shortly.", 0)
            }
            onStage?.invoke(ControllerConnectionStage.WIFI)
            stage = ControllerConnectionStage.REACHABILITY
            val activeConnection = SessionWifiConnector
                .openControllerConnection(URL(trust.origin + "/api/v2" + path)) as HttpsURLConnection
            connection = activeConnection
            stage = ControllerConnectionStage.HTTPS
            activeConnection.sslSocketFactory = sslContext.socketFactory
            // Keep HttpsURLConnection's built-in hostname verification enabled.
            activeConnection.instanceFollowRedirects = false
            activeConnection.requestMethod = method
            activeConnection.connectTimeout = 4_000
            activeConnection.readTimeout = 8_000
            activeConnection.useCaches = false
            activeConnection.setRequestProperty("Accept", "application/json")
            activeConnection.setRequestProperty("Connection", "close")
            if (bearer != null) activeConnection.setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                activeConnection.doOutput = true
                activeConnection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                activeConnection.setFixedLengthStreamingMode(bytes.size)
                activeConnection.outputStream.use { it.write(bytes) }
            }
            if (onStage != null) {
                stage = ControllerConnectionStage.REACHABILITY
                onStage(stage)
                activeConnection.connect()
                // The platform performs TCP and TLS together; a TLS exception below
                // identifies handshake failures even if connect() never returns.
                onStage(ControllerConnectionStage.TLS)
                stage = ControllerConnectionStage.HTTPS
                onStage(stage)
            }
            val status = activeConnection.responseCode
            responseStatus = status
            val stream = if (status in 200..299) activeConnection.inputStream else activeConnection.errorStream
            val text = stream?.use { readResponseBody(it, 64 * 1024) }.orEmpty()
            val json = try {
                if (text.isBlank()) JSONObject() else JSONObject(text)
            } catch (_: Exception) {
                throw HardwareApiError("BAD_RESPONSE", "Controller returned invalid JSON.", status)
            }
            if (status !in 200..299 || !json.optBoolean("ok", false)) {
                val error = json.optJSONObject("error")
                throw HardwareApiError(
                    error?.optString("code")?.takeIf { it.isNotBlank() } ?: "REQUEST_REJECTED",
                    error?.optString("message")?.takeIf { it.isNotBlank() } ?: "Controller rejected the request.",
                    status,
                )
            }
            completed = true
            return json
        } catch (error: HardwareApiError) {
            if (error.status == 401 || error.status == 403) {
                diagnosticFailureStage = ControllerConnectionStage.AUTHENTICATION
            }
            if (onStage != null) throw ControllerConnectionException(stage, error)
            throw error
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ControllerConnectionException(stage, error)
        } catch (error: IOException) {
            val failure = ControllerConnectionException(connectionFailureStage(error, stage), error)
            diagnosticFailureStage = failure.stage
            throw failure
        } finally {
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            val outcome = if (completed) "completed" else "failed"
            val detail = "event=https_attempt attempt=$attempt outcome=$outcome elapsedMs=$elapsedMs " +
                "stage=${diagnosticFailureStage ?: stage} status=$responseStatus"
            if (completed) Log.d("SntchConnection", detail) else Log.w("SntchConnection", detail)
            connection?.disconnect()
            if (acquired) sockets.release()
        }
    }

    private fun connectionFailureStage(error: IOException, stage: ControllerConnectionStage): ControllerConnectionStage {
        // Android's HTTPS implementations may wrap a TLS or socket exception.
        val causes = error.connectionCauses()
        return when {
            causes.any { it is ControllerWifiUnavailable } -> ControllerConnectionStage.WIFI
            causes.any { it is SSLException || it is CertificateException } -> ControllerConnectionStage.TLS
            causes.any { it is ConnectException || it is NoRouteToHostException || it is UnknownHostException } ->
                ControllerConnectionStage.REACHABILITY
            causes.any { it is ProtocolException } -> ControllerConnectionStage.HTTPS
            else -> stage
        }
    }

    private fun readResponseBody(stream: java.io.InputStream, maxBytes: Int): String {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (output.size() + read > maxBytes) {
                throw HardwareApiError("RESPONSE_LIMIT", "Controller response exceeded the client limit.", 0)
            }
            output.write(buffer, 0, read)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun requireBearer(token: String) {
        require(token.matches(Regex("[0-9a-f]{64}"))) { "Teacher session token is invalid." }
    }

    private fun requireAdminKey(key: String) {
        require(key.matches(Regex("[0-9a-f]{64}"))) { "Administrator key is invalid." }
    }

    private fun requireHardwareId(value: String, label: String) {
        require(value.matches(Regex("[A-Za-z0-9_-]{1,32}"))) { "Invalid $label." }
    }

    private fun pinnedContext(pinned: ControllerTrust): SSLContext {
        val leaf = CertificateFactory.getInstance("X.509")
            .generateCertificate(pinned.certificatePem.toByteArray(Charsets.US_ASCII).inputStream()) as X509Certificate
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf(leaf)

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Client certificates are not accepted.")
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val server = chain?.firstOrNull()
                    ?: throw CertificateException("Controller certificate is missing.")
                server.checkValidity()
                val actual = MessageDigest.getInstance("SHA-256").digest(server.encoded)
                if (!MessageDigest.isEqual(actual, pinned.pinBytes)) {
                    throw CertificateException("Controller certificate fingerprint mismatch.")
                }
                if (!server.encoded.contentEquals(leaf.encoded)) {
                    throw CertificateException("Unexpected controller certificate.")
                }
                if (!server.subjectAlternativeNames.orEmpty().any { san -> san.size >= 2 && san[0] == 7 && san[1].toString() == pinned.address }) {
                    throw CertificateException("Controller certificate IP address mismatch.")
                }
                if (!server.hasControllerIdentity(pinned.hardwareId)) {
                    throw CertificateException(
                        "Controller certificate identity does not match the registered hardware ID.",
                    )
                }
            }
        }
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustManager), null) }
    }

    private companion object {
        // Firmware has three HTTPS sockets shared by all routes and client instances.
        val sockets = Semaphore(3, true)
        val nextHttpsAttempt = AtomicLong()
        const val RELAY_CHUNK_BYTES = 2048
        const val MAX_RELAY_ACTIVITY_BYTES = 524288
        const val MAX_RELAY_SUBMISSION_BYTES = 524288
    }
}
