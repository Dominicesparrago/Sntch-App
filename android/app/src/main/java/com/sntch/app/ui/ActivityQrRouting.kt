package com.sntch.app.ui

import com.sntch.app.data.SessionEntity
import com.sntch.app.data.V2RunState
import com.sntch.app.data.WorkEntity
/** A QR resolves only to the exact run returned for the authenticated student. */
fun resolveAuthenticatedActivityLocator(
    locator: ActivityRunLocator,
    trustedHardwareId: String,
    authenticatedRun: V2RunState?,
): V2RunState? {
    val run = authenticatedRun ?: return null
    if (trustedHardwareId.isBlank() || locator.hardwareId != trustedHardwareId) return null
    if (run.complete) return null
    return run.takeIf {
        locator.classroomId == it.classroomId &&
            locator.runId == it.runId &&
            locator.activityId == it.activityId
    }
}

/**
 * Resolve a typed ACTIVITY QR only to live activity work already joined by this
 * student. Classroom admission and CONTROL payloads are deliberately rejected.
 */
fun resolveAssignedActivityQr(
    raw: String,
    sessions: List<SessionEntity>,
    work: List<WorkEntity>,
    studentId: Int,
): WorkEntity? {
    if (studentId <= 0) return null
    val code = parseActivityAccessQr(raw) ?: return null
    val session = sessions.firstOrNull {
        it.refType == "activity" && it.state == "live" &&
            it.code.equals(code, ignoreCase = true) && it.joinedIds().contains(studentId)
    } ?: return null
    return work.firstOrNull {
        it.kind == "activity" && it.remoteId == session.refId
    }
}
