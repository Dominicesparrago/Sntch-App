package com.sntch.app.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class StudentRepository(
    private val context: Context,
    private val api: ControllerApi,
    private val db: SntchDatabase,
    private val prefs: AppPrefs,
    private val ownerProfileId: String? = null,
) {
    fun me(): Flow<List<StudentEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.students().observe(), emptyList())
    fun work(): Flow<List<WorkEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.work().observe(), emptyList())
    fun sessions(): Flow<List<SessionEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.sessions().observe(), emptyList())
    fun submissions(): Flow<List<SubmissionEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.submissions().observe(), emptyList())
    fun drafts(): Flow<List<DraftEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.drafts().observeForStudent(prefs.studentNumber), emptyList())

    suspend fun draftsFor(itemKey: String): List<DraftEntity> = withProfileOwner(ownerProfileId, prefs) {
        db.drafts().forItem(prefs.studentNumber, itemKey)
    }

    fun notifications(): Flow<List<NotificationEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.notifications().observe(notificationProfile()), emptyList())

    fun unreadNotifications(): Flow<Int> =
        prefs.profileScopedFlow(ownerProfileId, db.notifications().observeUnread(notificationProfile()), 0)

    suspend fun markNotificationRead(id: Long) = withProfileOwner(ownerProfileId, prefs) {
        db.notifications().markRead(id, notificationProfile())
    }

    suspend fun markAllNotificationsRead() = withProfileOwner(ownerProfileId, prefs) {
        db.notifications().markAllRead(notificationProfile())
    }

    private fun notificationProfile(): String =
        "student:" + (ownerProfileId ?: prefs.studentNumber.trim().lowercase().ifBlank { "local" })

    val signedIn: Boolean get() = prefs.studentToken.isNotBlank()

    /**
     * Joining is the controller's decision: it validates the number against the
     * roster, the section against the session target, and issues the token.
     */
    suspend fun signIn(studentNumber: String, sessionCode: String) = withProfileOwner(ownerProfileId, prefs) {
        val join = api.studentJoin(sessionCode.uppercase().trim(), studentNumber.trim())
        prefs.studentToken = join.token
        prefs.studentNumber = join.student.number.ifBlank { studentNumber.trim() }
        prefs.studentName = join.student.name
        prefs.studentId = join.student.id
        prefs.studentSection = join.student.section
        prefs.studentSessionCode = sessionCode.uppercase().trim()
        prefs.role = "student"
        db.students().replace(listOf(StudentEntity(join.student.id, join.student.number, join.student.name, join.student.section)))
        db.work().clear()
        refresh()
    }

    /**
     * Offline sign-in uses the roster and token already cached on this device.
     * It is only allowed for the same student number the controller issued.
     */
    fun canSignInOffline(studentNumber: String): Boolean =
        prefs.studentToken.isNotBlank() &&
            prefs.studentNumber.isNotBlank() &&
            prefs.studentNumber.equals(studentNumber.trim(), ignoreCase = true)

    suspend fun signInOffline(studentNumber: String): Boolean = withProfileOwner(ownerProfileId, prefs) {
        if (!canSignInOffline(studentNumber)) return@withProfileOwner false
        prefs.role = "student"
        true
    }

    suspend fun refresh() = withProfileOwner(ownerProfileId, prefs) {
        val token = prefs.studentToken
        if (token.isBlank()) return@withProfileOwner
        val snapshot = api.studentState(token)
        prefs.studentName = snapshot.me.name.ifBlank { prefs.studentName }
        prefs.studentSection = snapshot.me.section.ifBlank { prefs.studentSection }
        prefs.studentId = if (snapshot.me.id != 0) snapshot.me.id else prefs.studentId

        db.students().replace(
            listOf(
                StudentEntity(
                    id = snapshot.me.id,
                    number = snapshot.me.number,
                    name = snapshot.me.name,
                    section = snapshot.me.section,
                ),
            ),
        )
        val previousWork = db.work().all().associateBy { it.key }
        db.work().replace(
            snapshot.availableWork.map {
                WorkEntity(
                    key = it.key,
                    remoteId = it.id,
                    kind = it.kind,
                    title = it.title,
                    instructions = it.instructions,
                    durationMin = it.durationMin,
                    passingPct = it.passingPct,
                    questionCount = it.questionCount,
                    status = it.status,
                    submitted = it.submitted,
                )
            },
        )
        db.sessions().replace(
            snapshot.session?.let {
                listOf(
                    SessionEntity(
                        id = it.id,
                        code = it.code,
                        refType = it.refType,
                        refId = it.refId,
                        title = it.title,
                        target = it.target,
                        state = it.state,
                        expiresInSec = it.expiresInSec,
                        createdMs = it.createdMs,
                        startedMs = it.startedMs,
                        endedMs = it.endedMs,
                        joined = it.joined.joinToString(","),
                        itemStatus = it.itemStatus,
                    ),
                )
            } ?: emptyList(),
        )
        val previousSubmissions = db.submissions().all().associateBy { it.key }
        val pending = db.submissions().pending()
        db.submissions().clearConfirmed()
        val confirmed = snapshot.submissions.map { toEntity(it) }
        db.submissions().upsertAll(confirmed + pending)
        recordNotifications(
            assigned = db.work().all(),
            previousWork = previousWork,
            submissions = confirmed,
            previousSubmissions = previousSubmissions,
        )
        db.meta().put(MetaEntity("student.lastSync", System.currentTimeMillis().toString()))
    }

    /**
     * Assignments and released results become notifications only after this
     * profile has cached a first snapshot, so signing in does not notify for
     * work the student already had before the app was opened.
     */
    private suspend fun recordNotifications(
        assigned: List<WorkEntity>,
        previousWork: Map<String, WorkEntity>,
        submissions: List<SubmissionEntity>,
        previousSubmissions: Map<String, SubmissionEntity>,
    ) {
        val profile = notificationProfile()
        val seedKey = "notifications.seeded.$profile"
        val seeded = db.meta().get(seedKey) == "1"
        db.meta().put(MetaEntity(seedKey, "1"))
        if (!seeded) return
        assigned.forEach { item ->
            if (item.key in previousWork) return@forEach
            db.notifications().insert(
                NotificationEntity(
                    profileKey = profile,
                    text = "${item.title.ifBlank { "An activity" }} was assigned to your classroom.",
                    targetType = "work",
                    targetKey = item.key,
                    atMs = System.currentTimeMillis(),
                    dedupeKey = "work:$profile:${item.key}",
                ),
            )
        }
        submissions.forEach { row ->
            val before = previousSubmissions[row.key] ?: return@forEach
            if (!before.reviewed && row.reviewed) {
                db.notifications().insert(
                    NotificationEntity(
                        profileKey = profile,
                        text = "Results released for ${row.title.ifBlank { "an activity" }}.",
                        targetType = "result",
                        targetKey = row.key,
                        atMs = System.currentTimeMillis(),
                        dedupeKey = "result:$profile:${row.remoteId}",
                    ),
                )
            }
        }
    }

    suspend fun startExam(examId: Int): ExamAttempt = withProfileOwner(ownerProfileId, prefs) {
        val attempt = api.startExam(prefs.studentToken, examId)
        db.meta().put(MetaEntity("attempt.${attempt.examId}", attemptToJson(attempt).toString()))
        attempt
    }

    suspend fun saveAnswer(itemKey: String, questionId: Int, value: String) = withProfileOwner(ownerProfileId, prefs) {
        db.drafts().upsert(
            DraftEntity(
                key = "${prefs.studentNumber}|$itemKey|$questionId",
                studentNumber = prefs.studentNumber,
                itemKey = itemKey,
                questionId = questionId,
                value = value,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Autosave to the controller; failures stay local and are retried. */
    suspend fun autosave(examId: Int, answers: Map<String, Any>) = withProfileOwner(ownerProfileId, prefs) {
        enqueue(
            "student.answers",
            JSONObject()
                .put("examId", examId)
                .put("answers", answersToJson(answers))
                .put("sessionCode", prefs.studentSessionCode)
                .put("studentNumber", prefs.studentNumber),
        )
    }

    /** Queue an untrusted client-side exam lifecycle signal for the controller. */
    suspend fun reportIntegrity(examId: Int, eventType: String) = withProfileOwner(ownerProfileId, prefs) {
        enqueue(
            "student.integrity",
            JSONObject()
                .put("examId", examId)
                .put("eventType", eventType)
                .put("sessionCode", prefs.studentSessionCode)
                .put("studentNumber", prefs.studentNumber),
        )
    }

    /**
     * Queues a submission with an idempotent client key. The local receipt is
     * marked pending until the controller confirms it.
     */
    suspend fun submit(
        itemKey: String,
        refType: String,
        refId: Int,
        title: String,
        answers: Map<String, Any>,
        text: String? = null,
    ): String = withProfileOwner(ownerProfileId, prefs) {
        val clientId = UUID.randomUUID().toString()
        db.submissions().upsert(
            SubmissionEntity(
                key = clientId,
                remoteId = 0,
                refType = refType,
                refId = refId,
                // The controller owns the session id; 0 marks "not confirmed yet".
                sessionId = 0,
                studentId = prefs.studentId,
                studentName = prefs.studentName,
                title = title,
                status = "pending",
                score = 0,
                total = 0,
                percent = 0,
                passed = false,
                timeout = false,
                submittedMs = System.currentTimeMillis(),
                reviewed = false,
                answersJson = answersToJson(answers).toString(),
                pendingSync = true,
            ),
        )
        enqueue(
            "student.submit",
            JSONObject()
                .put("itemKey", itemKey)
                .put("refType", refType)
                .put("refId", refId)
                .put("answers", answersToJson(answers))
                .put("clientKey", clientId)
                .put("text", text.orEmpty())
                .put("sessionCode", prefs.studentSessionCode)
                .put("studentNumber", prefs.studentNumber),
            clientId = clientId,
        )
        clientId
    }

    suspend fun detail(submissionId: Int): SubmissionDetail = withProfileOwner(ownerProfileId, prefs) {
        api.studentSubmission(prefs.studentToken, submissionId)
    }

    suspend fun signOut() = withProfileOwner(ownerProfileId, prefs) {
        val token = prefs.studentToken
        if (token.isNotBlank()) {
            try {
                api.leave(token)
            } catch (error: Exception) {
                // Offline sign-out still clears the device.
            }
        }
        prefs.clearStudentSession()
        db.sessions().replace(emptyList())
        db.work().clear()
    }

    private suspend fun enqueue(kind: String, payload: JSONObject, clientId: String = UUID.randomUUID().toString()) {
        db.outbox().insert(
            OutboxEntity(
                clientId = clientId,
                kind = kind,
                payload = payload.toString(),
                createdAt = System.currentTimeMillis(),
            ),
        )
        SyncScheduler.enqueue(context)
    }

    private fun answersToJson(answers: Map<String, Any>): JSONObject {
        val json = JSONObject()
        answers.forEach { (key, value) -> json.put(key, value) }
        return json
    }

    private fun attemptToJson(attempt: ExamAttempt): JSONObject = JSONObject()
        .put("examId", attempt.examId)
        .put("title", attempt.title)
        .put("durationMin", attempt.durationMin)
        .put("passingPct", attempt.passingPct)
        .put("remainingSec", attempt.remainingSec)
        .put("answers", answersToJson(attempt.answers))
        .put(
            "questions",
            JSONArray().apply {
                attempt.questions.forEach {
                    put(
                        JSONObject()
                            .put("id", it.id)
                            .put("type", it.type)
                            .put("prompt", it.prompt)
                            .put("options", JSONArray(it.options)),
                    )
                }
            },
        )
}
