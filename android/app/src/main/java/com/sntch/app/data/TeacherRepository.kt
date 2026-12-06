package com.sntch.app.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** A question drafted in the app before it is sent to the controller. */
data class NewQuestion(
    val type: String, // mc | text | tf | enumeration | essay | fill_blanks | matching | ordering | image | four_pics_one_word | questionnaire
    val prompt: String,
    val options: List<String> = emptyList(),
    val correct: Int = 0,
    val keys: List<String> = emptyList(),
    val imageBase64: String = "",
    val imageMimeType: String = "",
    val imageAltText: String = "",
    val authoring: QuestionAuthoring = QuestionAuthoring(),
)

data class PendingSessionDeletion(
    val sessionId: Int,
    val title: String,
    val backupPresent: Boolean,
    val backupBytes: Int,
    val localBackupSaved: Boolean,
)

class TeacherRepository(
    private val context: Context,
    private val api: ControllerApi,
    private val db: SntchDatabase,
    private val prefs: AppPrefs,
    private val ownerProfileId: String? = null,
) {
    fun students(): Flow<List<StudentEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.students().observe(), emptyList())
    fun items(): Flow<List<ItemEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.items().observe(), emptyList())
    fun attendance(): Flow<List<AttendanceEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.attendance().observe(), emptyList())
    fun sessions(): Flow<List<SessionEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.sessions().observe(), emptyList())
    fun submissions(): Flow<List<SubmissionEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.submissions().observe(), emptyList())
    fun events(): Flow<List<EventEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.events().observe(), emptyList())
    fun device(): Flow<DeviceEntity?> =
        prefs.profileScopedFlow(ownerProfileId, db.device().observe(), null)
    fun pending(): Flow<List<OutboxEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.outbox().observe(), emptyList())
    fun questions(itemKey: String): Flow<List<QuestionEntity>> =
        prefs.profileScopedFlow(ownerProfileId, db.items().observeQuestions(itemKey), emptyList())

    /** Replace a locally authored question set without sending it to firmware. */
    suspend fun saveLocalQuestions(itemKey: String, questions: List<NewQuestion>) = withProfileOwner(ownerProfileId, prefs) {
        require(itemKey.startsWith("local:")) { "Only locally authored activities can be edited here." }
        val item = db.items().all().firstOrNull { it.key == itemKey }
            ?: throw IllegalArgumentException("This local activity no longer exists.")
        db.outbox().pendingIdsForLocalItem(itemKey).forEach { db.outbox().deletePending(it) }
        db.items().clearQuestions(itemKey)
        db.items().upsertQuestions(questions.mapIndexed { index, question ->
            question.toEntity(itemKey, index, index + 1)
        })
        db.items().upsert(listOf(item.copy(questionCount = questions.size, status = "local_only")))
    }

    // Academic notifications are local, profile-scoped records derived from
    // controller state. They are separate from the hardware event log.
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
        "teacher:" + (ownerProfileId ?: prefs.teacherEmail.trim().lowercase().ifBlank { "local" })

    val signedIn: Boolean get() = prefs.teacherToken.isNotBlank()

    /** The controller validates the account. The email is the device's display identity. */
    suspend fun signIn(email: String, pin: String) = withProfileOwner(ownerProfileId, prefs) {
        val token = api.teacherLogin(pin)
        prefs.teacherToken = token
        prefs.teacherEmail = email.trim()
        prefs.role = "teacher"
        refresh()
    }

    suspend fun signOut() = withProfileOwner(ownerProfileId, prefs) {
        prefs.clearTeacherSession()
        prefs.clearV2TeacherSession()
        db.students().replace(emptyList())
        db.items().replace(emptyList())
        db.sessions().replace(emptyList())
        db.events().replace(emptyList())
    }

    suspend fun refresh() = withProfileOwner(ownerProfileId, prefs) {
        val token = prefs.teacherToken
        if (token.isBlank()) return@withProfileOwner
        val snapshot = api.teacherState(token)

        db.students().replace(
            snapshot.students.map { StudentEntity(it.id, it.number, it.name, it.section, it.email) },
        )
        val items = snapshot.activities.map { item ->
            val entity = item.toEntity()
            entity.copy(questionCount = maxOf(entity.questionCount, db.items().questions(entity.key).size))
        }
        // Keep optimistic local items that are still waiting in the outbox.
        val local = db.items().all().filter { it.key.startsWith("local:") }
        db.items().replace(items + local)
        snapshot.activities.forEach { item ->
            db.items().upsertQuestions(item.questions.mapIndexed { index, question -> question.toEntity(item.key, index) })
        }

        val confirmedAttendance = snapshot.attendance.flatMap { day ->
            day.marks.map { mark ->
                AttendanceEntity(
                    key = attendanceKey(day.date, day.section, mark.studentId),
                    date = day.date,
                    section = day.section,
                    studentId = mark.studentId,
                    status = mark.status,
                    pendingSync = false,
                )
            }
        }
        db.attendance().clearConfirmed()
        db.attendance().upsert(confirmedAttendance)

        // Pending local submissions survive a refresh until the controller confirms them.
        val previousSubmissions = db.submissions().all().associateBy { it.key }
        val pendingSubmissions = db.submissions().pending()
        db.submissions().clearConfirmed()
        val received = snapshot.submissions.map { toEntity(it) }
        db.submissions().upsertAll(received + pendingSubmissions)
        recordSubmissionNotifications(received, previousSubmissions)

        db.sessions().replace(
            snapshot.sessions.map {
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
                )
            },
        )
        db.events().replace(
            snapshot.events.distinctBy { it.atMs to it.text }.map { EventEntity(atMs = it.atMs, text = it.text, tone = it.tone) },
        )
        snapshot.device?.let { device ->
            db.device().upsert(
                DeviceEntity(
                    firmware = device.firmware,
                    name = device.name,
                    ip = device.ip,
                    ssid = device.ssid,
                    uptimeMs = device.uptimeMs,
                    students = device.students,
                    openSessions = device.openSessions,
                    storageUsed = device.storageUsed,
                    storageTotal = device.storageTotal,
                    freeHeap = device.freeHeap,
                    storageError = device.storageError,
                    latencyMs = device.latencyMs,
                    lastSyncMs = device.lastSyncMs,
                ),
            )
        }
        db.meta().put(MetaEntity("teacher.lastSync", System.currentTimeMillis().toString()))
    }

    suspend fun upsertRoster(entries: List<RosterEntry>) = withProfileOwner(ownerProfileId, prefs) {
        require(entries.isNotEmpty())
        val existing = db.students().all().associateBy { it.number }
        // Optimistic cache entry so the roster is usable before the controller confirms.
        val optimistic = entries.mapIndexed { index, entry ->
            StudentEntity(
                id = existing[entry.number]?.id ?: -(System.currentTimeMillis().toInt() + index),
                number = entry.number,
                name = entry.name,
                section = entry.section,
                email = entry.email.ifBlank { existing[entry.number]?.email.orEmpty() },
            )
        }
        db.students().upsert(optimistic)
        enqueue(
            kind = "roster.upsert",
            payload = JSONObject()
                .put("students", JSONArray().apply {
                    entries.forEach {
                        put(JSONObject().put("number", it.number).put("name", it.name).put("section", it.section)
                            .apply { if (it.email.isNotBlank()) put("email", it.email) })
                    }
                }),
        )
    }

    suspend fun saveAttendance(date: String, section: String, marks: Map<Int, String>) = withProfileOwner(ownerProfileId, prefs) {
        require(marks.isNotEmpty())
        db.attendance().upsert(
            marks.map { (studentId, status) ->
                AttendanceEntity(
                    key = attendanceKey(date, section, studentId),
                    date = date,
                    section = section,
                    studentId = studentId,
                    status = status,
                    pendingSync = true,
                )
            },
        )
        enqueue(
            kind = "attendance.save",
            payload = JSONObject()
                .put("date", date)
                .put("section", section)
                .put("marks", JSONArray().apply {
                    marks.forEach { (id, status) ->
                        put(JSONObject().put("studentId", id).put("status", status))
                    }
                }),
        )
    }

    suspend fun markAllPresent(date: String, section: String) = withProfileOwner(ownerProfileId, prefs) {
        val students = db.students().all().filter { it.section == section }
        db.attendance().upsert(
            students.map {
                AttendanceEntity(
                    key = attendanceKey(date, section, it.id),
                    date = date,
                    section = section,
                    studentId = it.id,
                    status = "present",
                    pendingSync = true,
                )
            },
        )
        enqueue(
            kind = "attendance.all",
            payload = JSONObject()
                .put("date", date)
                .put("section", section)
                .put("status", "present"),
        )
    }

    suspend fun createExam(
        title: String,
        instructions: String,
        section: String,
        durationMin: Int,
        passingPct: Int,
        questions: List<NewQuestion>,
        publish: Boolean,
    ) = withProfileOwner(ownerProfileId, prefs) {
        val localKey = "local:${UUID.randomUUID()}"
        db.items().upsert(
            listOf(
                ItemEntity(
                    key = localKey,
                    remoteId = 0,
                    kind = "exam",
                    title = title,
                    description = "",
                    instructions = instructions,
                    target = section,
                    status = if (questions.all(::isLegacyWireQuestion)) "pending" else "local_only",
                    durationMin = durationMin,
                    passingPct = passingPct,
                    questionCount = questions.size,
                ),
            ),
        )
        db.items().upsertQuestions(questions.mapIndexed { index, q -> q.toEntity(localKey, index, index + 1) })
        if (questions.all(::isLegacyWireQuestion)) {
            enqueue(
                kind = "exam.create",
                payload = JSONObject()
                    .put("localKey", localKey)
                    .put("publish", publish)
                    .put("payload", examPayload(title, instructions, section, durationMin, passingPct, questions)),
            )
        }
        localKey
    }

    suspend fun createActivity(
        title: String,
        instructions: String,
        section: String,
        publish: Boolean,
        questions: List<NewQuestion>,
    ) = withProfileOwner(ownerProfileId, prefs) {
        val localKey = "local:${UUID.randomUUID()}"
        db.items().upsert(
            listOf(
                ItemEntity(
                    key = localKey,
                    remoteId = 0,
                    kind = "activity",
                    title = title,
                    description = "",
                    instructions = instructions,
                    target = section,
                    status = if (questions.all(::isLegacyWireQuestion)) "pending" else "local_only",
                    durationMin = 0,
                    passingPct = 0,
                    questionCount = questions.size,
                ),
            ),
        )
        db.items().upsertQuestions(questions.mapIndexed { index, question -> question.toEntity(localKey, index, index + 1) })
        // Unsupported authoring types stay local. Never enqueue them through
        // the text-only controller API where their answer structure is lost.
        if (questions.all(::isLegacyWireQuestion)) {
            enqueue(
                kind = "activity.create",
                payload = JSONObject()
                    .put("localKey", localKey)
                    .put("publish", publish)
                    .put(
                        "payload",
                        JSONObject()
                            .put("title", title)
                            .put("instructions", instructions)
                            .put("target", section)
                            .put("description", ""),
                    ),
            )
        }
        localKey
    }

    suspend fun publish(kind: String, id: Int) = withProfileOwner(ownerProfileId, prefs) {
        enqueue(
            "item.action",
            JSONObject().put("kind", kind).put("id", id).put("action", "publish"),
        )
    }

    suspend fun archive(kind: String, id: Int) = withProfileOwner(ownerProfileId, prefs) {
        enqueue(
            "item.action",
            JSONObject().put("kind", kind).put("id", id).put("action", "complete"),
        )
    }

    suspend fun createSession(refType: String, refId: Int, expiresInMin: Int) = withProfileOwner(ownerProfileId, prefs) {
        enqueue(
            "session.create",
            JSONObject()
                .put("refType", refType)
                .put("refId", refId)
                .put("expiresInMin", expiresInMin),
        )
    }

    suspend fun sessionAction(id: Int, action: String) = withProfileOwner(ownerProfileId, prefs) {
        enqueue("session.action", JSONObject().put("id", id).put("action", action))
    }

    /**
     * Saves a controller-provided deletion backup to app-private storage before
     * acknowledging deletion. A failed fetch/save triggers cancellation; a failed
     * acknowledgment leaves the durable backup and remote pending item available
     * for retry.
     */
    suspend fun deleteSessionWithBackup(id: Int): File = withProfileOwner(ownerProfileId, prefs) {
        require(id > 0) { "Session ID is invalid." }
        val token = prefs.teacherToken
        require(token.isNotBlank()) { "Sign in to the teacher controller first." }
        api.requestSessionDeletion(token, id)
        try {
            persistAndAcknowledgeSessionDeletion(token, id)
        } catch (failure: Exception) {
            // If a verified backup already exists, preserve the pending server copy
            // for retry. Otherwise restore the session rather than discard its data.
            if (!sessionBackupFile(id).isFile) runCatching { api.cancelSessionDeletion(token, id) }
            throw failure
        }
    }

    suspend fun retrySessionDeletionBackup(id: Int): File = withProfileOwner(ownerProfileId, prefs) {
        require(id > 0) { "Session ID is invalid." }
        val token = prefs.teacherToken
        require(token.isNotBlank()) { "Sign in to the teacher controller first." }
        persistAndAcknowledgeSessionDeletion(token, id)
    }

    suspend fun pendingSessionDeletions(): List<PendingSessionDeletion> = withProfileOwner(ownerProfileId, prefs) {
        val token = prefs.teacherToken
        require(token.isNotBlank()) { "Sign in to the teacher controller first." }
        val pending = api.pendingSessionDeletions(token)
        buildList {
            for (index in 0 until pending.length()) {
                val entry = pending.optJSONObject(index) ?: continue
                val id = entry.optInt("sessionId", -1)
                if (id <= 0) continue
                add(
                    PendingSessionDeletion(
                        sessionId = id,
                        title = entry.optString("title").ifBlank { "Session $id" },
                        backupPresent = entry.optBoolean("backupPresent"),
                        backupBytes = entry.optInt("backupBytes"),
                        localBackupSaved = sessionBackupFile(id).isFile,
                    ),
                )
            }
        }
    }

    suspend fun cancelSessionDeletion(id: Int) = withProfileOwner(ownerProfileId, prefs) {
        require(id > 0) { "Session ID is invalid." }
        val token = prefs.teacherToken
        require(token.isNotBlank()) { "Sign in to the teacher controller first." }
        api.cancelSessionDeletion(token, id)
    }

    private fun persistAndAcknowledgeSessionDeletion(token: String, id: Int): File {
        val backup = api.sessionDeletionBackup(token, id)
        require(
            backup.optInt("v", -1) == 1 &&
                backup.optString("type") == "sntch-deletion-backup",
        ) {
            "The controller returned an unsupported session backup."
        }
        val session = backup.optJSONObject("session")
            ?: error("The controller backup does not include its session record.")
        require(session.optInt("id", -1) == id) {
            "The controller backup belongs to a different session."
        }
        require(backup.toString().toByteArray(Charsets.UTF_8).size <= MAX_SESSION_BACKUP_BYTES) {
            "The session backup exceeds the safe local storage limit."
        }
        val file = sessionBackupFile(id)
        writeSessionBackup(file, backup.toString())
        api.acknowledgeSessionDeletion(token, id)
        return file
    }

    private fun sessionBackupFile(id: Int): File =
        File(File(context.filesDir, "session-deletion-backups"), "session-$id.json")

    private fun writeSessionBackup(file: File, content: String) {
        val directory = file.parentFile ?: error("Session backup directory is unavailable.")
        check(directory.exists() || directory.mkdirs()) { "Session backup directory could not be created." }
        val temporary = File(directory, "${file.name}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            check(temporary.renameTo(file)) { "The verified session backup could not be committed locally." }
        } finally {
            temporary.delete()
        }
    }

    suspend fun reviewSubmission(id: Int) = withProfileOwner(ownerProfileId, prefs) {
        enqueue("submission.review", JSONObject().put("id", id))
    }

    suspend fun setShowCorrect(value: Boolean) = withProfileOwner(ownerProfileId, prefs) {
        prefs.showCorrect = value
        if (prefs.teacherToken.isNotBlank()) {
            enqueue("settings.showCorrect", JSONObject().put("value", value))
        }
    }

    suspend fun submissionDetail(id: Int): SubmissionDetail = withProfileOwner(ownerProfileId, prefs) {
        api.submissionDetail(prefs.teacherToken, id)
    }

    suspend fun dismissOutbox(id: String) = withProfileOwner(ownerProfileId, prefs) {
        db.outbox().delete(id)
    }

    private suspend fun enqueue(kind: String, payload: JSONObject) {
        db.outbox().insert(
            OutboxEntity(
                clientId = UUID.randomUUID().toString(),
                kind = kind,
                payload = payload.toString(),
                createdAt = System.currentTimeMillis(),
            ),
        )
        SyncScheduler.enqueue(context)
    }

    private fun examPayload(
        title: String,
        instructions: String,
        section: String,
        durationMin: Int,
        passingPct: Int,
        questions: List<NewQuestion>,
    ): JSONObject = JSONObject()
        .put("title", title)
        .put("instructions", instructions)
        .put("target", section)
        .put("durationMin", durationMin)
        .put("passingPct", passingPct)
        .put(
            "questions",
            JSONArray().apply {
                questions.forEach { q ->
                    val json = JSONObject().put("type", q.type).put("prompt", q.prompt)
                    if (q.type == "mc") {
                        json.put("options", JSONArray().apply { q.options.forEach { put(it) } })
                        json.put("correct", q.correct)
                    } else {
                        json.put("keys", JSONArray().apply { q.keys.forEach { put(it) } })
                    }
                    put(json)
                }
            },
        )

    /**
     * Notifies only for submissions that were not already cached. The first
     * authenticated refresh seeds the cache silently so a fresh install is not
     * flooded with every historical submission.
     */
    private suspend fun recordSubmissionNotifications(
        rows: List<SubmissionEntity>,
        previous: Map<String, SubmissionEntity>,
    ) {
        val profile = notificationProfile()
        val seedKey = "notifications.seeded.$profile"
        val seeded = db.meta().get(seedKey) == "1"
        db.meta().put(MetaEntity(seedKey, "1"))
        if (!seeded) return
        rows.forEach { row ->
            if (row.key in previous) return@forEach
            db.notifications().insert(
                NotificationEntity(
                    profileKey = profile,
                    text = "${row.studentName.ifBlank { "A student" }} submitted ${row.title.ifBlank { "an activity" }}.",
                    targetType = "submission",
                    targetKey = "${row.refType}:${row.refId}",
                    atMs = row.submittedMs.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    dedupeKey = "submission:$profile:${row.remoteId}:${row.studentId}",
                ),
            )
        }
    }

    companion object {
        private const val MAX_SESSION_BACKUP_BYTES = 1_048_576

        fun attendanceKey(date: String, section: String, studentId: Int) = "$date|$section|$studentId"
    }
}

internal fun Item.toEntity(): ItemEntity = ItemEntity(
    key = key,
    remoteId = id,
    kind = kind,
    title = title,
    description = description,
    instructions = instructions,
    target = target,
    status = status,
    durationMin = durationMin,
    passingPct = passingPct,
    questionCount = if (questionCount > 0) questionCount else questions.size,
)

internal fun com.sntch.app.data.Question.toEntity(
    itemKey: String,
    position: Int,
    remoteId: Int = id,
): QuestionEntity = QuestionEntity(
    key = "$itemKey#$remoteId",
    itemKey = itemKey,
    remoteId = remoteId,
    position = position,
    type = type,
    prompt = prompt,
    options = JSONArray(options).toString(),
    correct = correct,
    keys = JSONArray(keys).toString(),
)

/** Rebuild the authored question, including its answer key, from the local cache. */
internal fun QuestionEntity.toQuestion(): Question = Question(
    id = remoteId,
    type = type,
    prompt = prompt,
    options = stringList(options),
    correct = correct,
    keys = stringList(keys),
)

internal fun QuestionEntity.toNewQuestion(): NewQuestion = NewQuestion(
    type = type,
    prompt = prompt,
    options = stringList(options),
    correct = correct,
    keys = stringList(keys),
    imageBase64 = imageBase64,
    imageMimeType = imageMimeType,
    imageAltText = imageAltText,
    authoring = authoring(),
)

private fun stringList(raw: String): List<String> = try {
    val array = JSONArray(raw)
    (0 until array.length()).map { array.optString(it) }
} catch (error: Exception) {
    emptyList()
}

internal fun isLegacyWireQuestion(question: NewQuestion): Boolean =
    question.imageBase64.isBlank() &&
        (question.type == "text" || (question.type == "mc" && !question.authoring.multipleAnswers))

internal fun NewQuestion.toEntity(itemKey: String, position: Int, remoteId: Int): QuestionEntity = QuestionEntity(
    key = "$itemKey#$remoteId",
    itemKey = itemKey,
    remoteId = remoteId,
    position = position,
    type = type,
    prompt = prompt,
    options = JSONArray(options).toString(),
    correct = correct,
    keys = JSONArray(keys).toString(),
    imageBase64 = imageBase64,
    imageMimeType = imageMimeType,
    imageAltText = imageAltText,
    authoringJson = authoring.encode(),
)
