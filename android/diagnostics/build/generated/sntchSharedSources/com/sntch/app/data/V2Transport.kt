package com.sntch.app.data

import org.json.JSONObject

/**
 * The HTTPS v2 calls the Android repositories depend on. [HardwareV2Api] is the
 * production implementation; tests supply a recording fake so workflow order,
 * resume and checksum handling can be verified without a physical controller.
 *
 * The signatures intentionally mirror the firmware routes in
 * `firmware/lib/sntch_core/src/hardware.cpp`, `admission.cpp` and `packages.cpp`.
 */
interface V2Transport {
    fun capabilities(): HardwareCapabilities

    fun pairTeacher(
        pin: String?,
        invitation: String?,
        profileId: String,
        installationId: String,
        installationKey: String,
    ): TeacherPairingResult

    fun teacherState(token: String): JSONObject
    fun heartbeat(token: String, teacherTimeMs: Long): JSONObject
    fun logout(token: String)
    fun recover(token: String, teacherTimeMs: Long, timeVerified: Boolean): JSONObject

    fun classrooms(token: String): JSONObject
    fun createClassroom(token: String, classroomId: String, name: String): JSONObject
    fun openClassroom(token: String, classroomId: String): JSONObject
    fun setEnrollmentPolicy(token: String, enrollmentOpen: Boolean?, autoApprove: Boolean?): JSONObject
    fun rotateClassroomCode(token: String): JSONObject
    fun grantStudent(token: String, profileId: String, installationId: String, studentNumber: String): JSONObject
    fun reviewStudent(token: String, profileId: String, installationId: String, approve: Boolean): JSONObject
    fun revokeStudent(token: String, profileId: String): JSONObject

    fun joinAdmission(grant: String, classroomId: String, profileId: String, installationId: String): JSONObject
    fun studentAdmission(studentBearer: String): JSONObject
    fun queueStudentTransfer(studentBearer: String, purpose: String): JSONObject
    fun cancelStudentTransfer(studentBearer: String): JSONObject

    fun configureRun(
        token: String,
        runId: String,
        activityId: String,
        startAtMs: Long,
        deadlineAtMs: Long,
        rulesVersion: Int,
    ): JSONObject
    fun runState(token: String?, studentBearer: String? = null): JSONObject
    fun markStudentReady(
        studentBearer: String,
        runId: String,
        rulesVersion: Int,
        startAtMs: Long,
        deadlineAtMs: Long,
        rulesAccepted: Boolean,
        compatible: Boolean,
    ): JSONObject
    fun completeRun(token: String, runId: String): JSONObject

    fun listSubmissions(token: String): JSONObject
    fun listArchivedRuns(token: String): JSONObject =
        throw UnsupportedOperationException("Archive reconciliation is not available on this transport.")
    fun listArchivedSubmissions(token: String, classroomId: String, runId: String): JSONObject =
        throw UnsupportedOperationException("Archive reconciliation is not available on this transport.")
    fun getArchivedSubmissionRecord(
        token: String,
        classroomId: String,
        runId: String,
        id: String,
        record: String,
    ): JSONObject = throw UnsupportedOperationException("Archive reconciliation is not available on this transport.")
    fun getArchivedSubmissionChunk(
        token: String,
        classroomId: String,
        runId: String,
        id: String,
        index: Int,
    ): ByteArray = throw UnsupportedOperationException("Archive reconciliation is not available on this transport.")
    fun reconcileArchivedSubmission(
        token: String,
        classroomId: String,
        runId: String,
        id: String,
        action: String,
        crc32: String,
    ): JSONObject = throw UnsupportedOperationException("Archive reconciliation is not available on this transport.")
    fun putPackageManifest(token: String, kind: String, id: String, manifest: JSONObject): JSONObject
    fun getPackageManifest(token: String, kind: String, id: String): JSONObject
    fun putPackageChunk(token: String, kind: String, id: String, index: Int, data: ByteArray): JSONObject
    fun getPackageChunk(token: String, kind: String, id: String, index: Int): ByteArray
    fun commitPackage(token: String, kind: String, id: String): JSONObject
    fun packageReceipt(token: String, kind: String, id: String): JSONObject
    fun acknowledgeActivity(token: String, id: String, crc32: String): JSONObject
    fun confirmSubmissionDelivery(token: String, id: String, crc32: String): JSONObject
    fun acknowledgeSubmission(token: String, id: String, crc32: String): JSONObject

    /** Student asks the teacher to relay the named activity for the active run. */
    fun requestRelayActivity(studentBearer: String, runId: String, activityId: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun listRelayActivityRequests(token: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun putRelayActivityManifest(
        token: String, transferId: String, activityId: String, runId: String,
        version: Int, bytes: Int, crc32: String,
    ): JSONObject = throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun putRelayActivityChunk(token: String, transferId: String, index: Int, data: ByteArray): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun finishRelayActivity(token: String, transferId: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun getRelayActivityManifest(studentBearer: String, transferId: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun getRelayActivityChunk(studentBearer: String, transferId: String, index: Int): ByteArray =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun acknowledgeRelayActivityChunk(studentBearer: String, transferId: String, index: Int): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun completeRelayActivity(studentBearer: String, transferId: String, crc32: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")

    fun putRelaySubmissionManifest(
        studentBearer: String, id: String, runId: String, version: Int, bytes: Int, crc32: String,
    ): JSONObject = throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun putRelaySubmissionChunk(studentBearer: String, id: String, index: Int, data: ByteArray): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun finishRelaySubmission(studentBearer: String, id: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun getRelaySubmissionReceipt(studentBearer: String, id: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun listRelaySubmissions(token: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun getRelaySubmissionManifest(token: String, id: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun getRelaySubmissionChunk(token: String, id: String, index: Int): ByteArray =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun acknowledgeRelaySubmissionChunk(token: String, id: String, index: Int): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
    fun confirmRelaySubmissionDelivery(token: String, id: String, crc32: String): JSONObject =
        throw UnsupportedOperationException("Volatile relay is not available on this transport.")
}
