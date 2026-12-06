package com.sntch.app.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Drains the outbox. Every item is one intent; the controller accepts or
 * rejects it. Rejections stay in the outbox with their reason so the teacher
 * can fix or dismiss them, and nothing is silently dropped.
 */
class OutboxRunner(
    private val db: SntchDatabase,
    private val api: ControllerApi,
    private val prefs: AppPrefs,
    private val teacher: TeacherRepository,
    private val student: StudentRepository,
    private val ownerProfileId: String? = null,
) {
    sealed interface Outcome {
        data object Empty : Outcome
        data object Done : Outcome
        data object NeedsSignIn : Outcome
    }

    suspend fun runOnce(): Outcome = withContext(Dispatchers.IO) {
        if (!ownerIsActive()) return@withContext Outcome.NeedsSignIn
        val pending = db.outbox().pending()
        if (pending.isEmpty()) return@withContext Outcome.Empty

        for (item in pending) {
            if (!ownerIsActive()) return@withContext Outcome.NeedsSignIn
            if (!apply(item)) return@withContext Outcome.NeedsSignIn
        }
        Outcome.Done
    }

    private fun ownerIsActive(): Boolean =
        prefs.activeDataProfileId == ownerProfileId.orEmpty()

    /** Returns false when the run must stop and wait for a fresh sign-in. */
    private suspend fun apply(item: OutboxEntity): Boolean {
        val payload = try {
            JSONObject(item.payload)
        } catch (error: Exception) {
            JSONObject()
        }
        return try {
            when (item.kind) {
                "roster.upsert" -> {
                    api.upsertStudents(token(), parseRoster(payload))
                    afterTeacherWrite()
                }

                "attendance.save" -> {
                    val marks = payload.optJSONArray("marks") ?: JSONArray()
                    for (index in 0 until marks.length()) {
                        val mark = marks.optJSONObject(index) ?: continue
                        api.markAttendance(
                            token(),
                            payload.str("date"),
                            payload.str("section"),
                            mark.str("status", "unmarked"),
                            mark.num("studentId"),
                        )
                    }
                    db.attendance().confirm(payload.str("date"), payload.str("section"))
                    afterTeacherWrite(keepAttendance = true)
                }

                "attendance.all" -> {
                    api.markAttendance(
                        token(),
                        payload.str("date"),
                        payload.str("section"),
                        payload.str("status", "present"),
                        null,
                    )
                    db.attendance().confirm(payload.str("date"), payload.str("section"))
                    afterTeacherWrite(keepAttendance = true)
                }

                "exam.create" -> {
                    val id = api.createExam(token(), payload.getJSONObject("payload"))
                    if (payload.optBoolean("publish", false)) api.itemAction(token(), "exam", id, "publish")
                    db.items().clearQuestions(payload.str("localKey"))
                    db.items().upsert(emptyList())
                    removeLocalItem(payload.str("localKey"))
                    afterTeacherWrite()
                }

                "activity.create" -> {
                    val id = api.createActivity(token(), payload.getJSONObject("payload"))
                    if (payload.optBoolean("publish", false)) api.itemAction(token(), "activity", id, "publish")
                    val localKey = payload.str("localKey")
                    db.items().moveQuestions(localKey, "activity:$id")
                    db.items().deleteByKey(localKey)
                    afterTeacherWrite()
                }

                "item.action" -> {
                    api.itemAction(token(), payload.str("kind"), payload.num("id"), payload.str("action"))
                    afterTeacherWrite()
                }

                "session.create" -> {
                    api.createSession(
                        token(),
                        payload.str("refType"),
                        payload.num("refId"),
                        payload.num("expiresInMin", 30),
                    )
                    afterTeacherWrite()
                }

                "session.action" -> {
                    api.sessionAction(token(), payload.num("id"), payload.str("action"))
                    afterTeacherWrite()
                }

                "submission.review" -> {
                    api.reviewSubmission(token(), payload.num("id"))
                    afterTeacherWrite(keepSubmissions = true)
                }

                "settings.showCorrect" -> {
                    api.setShowCorrect(token(), payload.bool("value", true))
                    afterTeacherWrite()
                }

                "student.answers" -> {
                    studentRequest(payload) { token ->
                        api.saveAnswers(token, payload.num("examId"), parseAnswers(payload))
                    }
                }

                "student.integrity" -> {
                    studentRequest(payload) { token ->
                        api.reportIntegrity(
                            token,
                            payload.num("examId"),
                            payload.str("eventType"),
                            item.clientId,
                        )
                    }
                }

                "student.submit" -> {
                    val response = studentRequest(payload) { token ->
                        api.submit(
                            token,
                            payload.str("refType"),
                            payload.num("refId"),
                            parseAnswers(payload),
                            payload.str("clientKey"),
                            text = payload.optString("text", "").ifBlank { null },
                        )
                    }
                    val summaryJson = response.optJSONObject("submission") ?: response
                    val confirmed = SubmissionSummary.parse(summaryJson)
                    db.submissions().delete(item.clientId)
                    db.submissions().upsert(
                        toEntity(confirmed, answers = payload.optJSONObject("answers")?.toString().orEmpty(), pending = false),
                    )
                    db.drafts().clear(prefs.studentNumber, payload.str("itemKey", "${payload.str("refType")}:${payload.num("refId")}"))
                    if (prefs.studentToken.isNotBlank()) {
                        try {
                            student.refresh()
                        } catch (error: Exception) {
                            // The submission is already accepted; a failed refresh
                            // must not turn it back into a pending item.
                        }
                    }
                }

                else -> {
                    db.outbox().mark(item.clientId, "rejected", "Unknown pending operation.")
                    return true
                }
            }
            db.outbox().delete(item.clientId)
            true
        } catch (error: ApiException) {
            if (error.isAuth) {
                db.outbox().mark(item.clientId, "needsSignIn", error.message)
                return false
            }
            if (error.isRetryable) {
                db.outbox().mark(item.clientId, "pending", error.message)
                throw error
            }
            // A rejected item stays visible with its reason.
            db.outbox().mark(item.clientId, "rejected", error.message)
            true
        }
    }

    private suspend fun removeLocalItem(localKey: String) {
        if (localKey.isBlank()) return
        db.items().clearQuestions(localKey)
        db.items().deleteByKey(localKey)
    }

    private suspend fun afterTeacherWrite(
        keepAttendance: Boolean = false,
        keepSubmissions: Boolean = false,
    ) {
        if (prefs.teacherToken.isBlank()) return
        try {
            if (keepAttendance) {
                // Confirmed marks already exist locally; the refresh replaces the
                // rest of the snapshot without resurrecting stale pending rows.
            }
            teacher.refresh()
        } catch (error: Exception) {
            // The write itself succeeded. A refresh failure is not a write failure.
        }
    }

    private fun token(): String {
        if (!ownerIsActive()) throw ApiException("UNAUTHORIZED", "Sign in again to sync.", 401)
        val value = prefs.teacherToken
        if (value.isBlank()) throw ApiException("UNAUTHORIZED", "Sign in again to sync.", 401)
        return value
    }

    private suspend fun <T> studentRequest(payload: JSONObject, call: (String) -> T): T {
        val token = studentToken(payload)
        return try {
            call(token)
        } catch (error: ApiException) {
            if (!error.isAuth) throw error
            call(studentToken(payload, forceJoin = true))
        }
    }

    private suspend fun studentToken(payload: JSONObject, forceJoin: Boolean = false): String {
        if (!ownerIsActive()) throw ApiException("UNAUTHORIZED", "Sign in again to sync.", 401)
        val existing = prefs.studentToken
        if (existing.isNotBlank() && !forceJoin) return existing
        val join = api.studentJoin(
            payload.str("sessionCode", prefs.studentSessionCode),
            payload.str("studentNumber", prefs.studentNumber),
        )
        prefs.studentToken = join.token
        return join.token
    }

    private fun parseAnswers(payload: JSONObject): Map<String, Any> {
        val answers = payload.optJSONObject("answers") ?: return emptyMap()
        val map = mutableMapOf<String, Any>()
        answers.keys().forEach { key ->
            when (val value = answers.opt(key)) {
                is Int -> map[key] = value
                is Double -> map[key] = value
                is String -> map[key] = value
                is Boolean -> map[key] = if (value) 1 else 0
            }
        }
        return map
    }

    private fun parseRoster(payload: JSONObject): List<RosterEntry> =
        payload.optJSONArray("students")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                RosterEntry(
                    number = entry.str("number"),
                    name = entry.str("name"),
                    section = entry.str("section"),
                    email = entry.str("email"),
                )
            }
        } ?: emptyList()
}

internal fun toEntity(
    summary: SubmissionSummary,
    answers: String = "",
    pending: Boolean = false,
): SubmissionEntity = SubmissionEntity(
    key = if (pending) "local:${summary.id}" else "remote:${summary.id}",
    remoteId = summary.id,
    refType = summary.refType,
    refId = summary.refId,
    sessionId = summary.sessionId,
    studentId = summary.studentId,
    studentName = summary.studentName,
    title = summary.title,
    status = summary.status,
    score = summary.score,
    total = summary.total,
    percent = summary.percent,
    passed = summary.passed,
    timeout = summary.timeout,
    submittedMs = summary.submittedMs,
    reviewed = summary.reviewed,
    answersJson = answers,
    pendingSync = pending,
)

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? com.sntch.app.SntchApplication ?: return Result.success()
        return try {
            val outcome = app.container.outboxForActiveOwner().runOnce()
            if (outcome == OutboxRunner.Outcome.NeedsSignIn) {
                Result.success(workDataOf("needsSignIn" to true))
            } else {
                Result.success()
            }
        } catch (error: ControllerUnreachable) {
            Result.retry()
        } catch (error: ApiException) {
            if (error.isRetryable) Result.retry() else Result.success()
        } catch (error: Exception) {
            Result.retry()
        }
    }
}

object SyncScheduler {
    private const val ONE_SHOT = "sntch-outbox"
    private const val PERIODIC = "sntch-outbox-periodic"

    fun enqueue(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                15,
                TimeUnit.SECONDS,
            )
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(ONE_SHOT, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun installPeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC, androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
