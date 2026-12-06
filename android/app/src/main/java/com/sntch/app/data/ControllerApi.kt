package com.sntch.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** The controller answered with its error envelope. */
class ApiException(
    val code: String,
    override val message: String,
    val status: Int,
) : Exception(message) {
    val isAuth: Boolean get() = status == 401 || code == "UNAUTHORIZED"
    val isRetryable: Boolean get() = status >= 500 || status == 429 || code == "RATE_LIMITED"
}

/** The controller could not be reached at all (wrong network, wrong address, offline). */
open class ControllerUnreachable(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Thin transport for the local protocol. One instance lives in the app
 * container; the base URL is read per call so re-pairing takes effect at once.
 */
internal fun interface ControllerConnectionOpener {
    fun open(url: URL): java.net.URLConnection
}

class ControllerApi private constructor(
    private val baseUrl: () -> String,
    private val connectionOpener: (URL) -> java.net.URLConnection,
) {
    constructor(baseUrl: () -> String) :
        this(baseUrl, SessionWifiConnector::openControllerConnection)

    internal constructor(baseUrl: () -> String, connectionOpener: ControllerConnectionOpener) :
        this(baseUrl, connectionOpener::open)

    private fun cleanBase(): String = baseUrl().trim().trimEnd('/')

    fun ping(): Boolean = try {
        health()
        true
    } catch (error: Exception) {
        false
    }

    fun health(): Health {
        val (body, latency) = timedGet("/api/health", null)
        return Health.parse(body, latency)
    }

    fun teacherLogin(pin: String): String {
        val body = request("POST", "/api/teacher/login", JSONObject().put("pin", pin), null)
        val token = body.str("teacherToken", body.str("token"))
        if (token.isBlank()) throw ApiException("INTERNAL", "The controller did not return a session.", 500)
        return token
    }

    fun teacherState(token: String): TeacherSnapshot {
        val (body, latency) = timedGet("/api/teacher/state", token)
        return TeacherSnapshot.parse(body, latency, System.currentTimeMillis())
    }

    private fun timedGet(path: String, token: String?): Pair<JSONObject, Int> {
        val start = System.nanoTime()
        val body = request("GET", path, null, token)
        val latency = ((System.nanoTime() - start) / 1_000_000).toInt()
        return body to latency
    }

    fun upsertStudents(token: String, entries: List<RosterEntry>): JSONObject {
        val students = JSONArray()
        entries.forEach { entry ->
            students.put(
                JSONObject()
                    .put("number", entry.number)
                    .put("name", entry.name)
                    .put("section", entry.section)
                    .apply { if (entry.email.isNotBlank()) put("email", entry.email) },
            )
        }
        return request("POST", "/api/teacher/students", JSONObject().put("students", students), token)
    }

    fun checkStudentRegistration(number: String, email: String) {
        val result = request("POST", "/api/student/register", JSONObject()
            .put("studentNumber", number)
            .put("email", normalizeSchoolEmail(email)), null)
        if (!result.optBoolean("ok")) throw ApiException("INTERNAL", "The controller did not confirm the roster match.", 200)
    }

    fun createExam(token: String, payload: JSONObject): Int =
        request("POST", "/api/teacher/exams", payload, token).num("id")

    fun createActivity(token: String, payload: JSONObject): Int =
        request("POST", "/api/teacher/activities", payload, token).num("id")

    fun itemAction(token: String, kind: String, id: Int, action: String) {
        val collection = if (kind == "exam") "exams" else "activities"
        request("POST", "/api/teacher/$collection/$id/$action", JSONObject(), token)
    }

    fun createSession(token: String, refType: String, refId: Int, expiresInMin: Int): Int =
        request(
            "POST",
            "/api/teacher/sessions",
            JSONObject()
                .put("refType", refType)
                .put("refId", refId)
                .put("expiresInMin", expiresInMin),
            token,
        ).num("id")

    fun sessionAction(token: String, id: Int, action: String) {
        request("POST", "/api/teacher/sessions/$id/$action", JSONObject(), token)
    }

    /** Queue the controller's backup-before-delete handoff for a terminal session. */
    fun requestSessionDeletion(token: String, id: Int) {
        request("POST", "/api/teacher/sessions/$id/delete", JSONObject(), token)
    }

    fun pendingSessionDeletions(token: String): JSONArray =
        request("GET", "/api/teacher/deletions", null, token).optJSONArray("pendingDeletions") ?: JSONArray()

    fun sessionDeletionBackup(token: String, id: Int): JSONObject =
        request("GET", "/api/teacher/deletions/$id", null, token)

    fun acknowledgeSessionDeletion(token: String, id: Int) {
        request("POST", "/api/teacher/deletions/$id/ack", JSONObject(), token)
    }

    fun cancelSessionDeletion(token: String, id: Int) {
        request("POST", "/api/teacher/deletions/$id/cancel", JSONObject(), token)
    }

    /** One mark, or all marks for a section when [status] is given. */
    fun markAttendance(
        token: String,
        date: String,
        section: String,
        status: String,
        studentId: Int? = null,
    ) {
        val body = JSONObject().put("date", date).put("section", section)
        if (studentId != null) body.put("studentId", studentId).put("status", status)
        else body.put("markAll", status)
        request("POST", "/api/teacher/attendance", body, token)
    }

    fun submissionDetail(token: String, id: Int): SubmissionDetail =
        SubmissionDetail.parse(request("GET", "/api/teacher/submissions/$id", null, token))

    fun reviewSubmission(token: String, id: Int) {
        request("POST", "/api/teacher/submissions/$id/review", JSONObject(), token)
    }

    fun setShowCorrect(token: String, showCorrect: Boolean) {
        request(
            "POST",
            "/api/teacher/settings",
            JSONObject().put("settings", JSONObject().put("showCorrect", showCorrect)),
            token,
        )
    }

    // ---------------------------------------------------------------- student

    data class JoinResult(val token: String, val student: Student, val session: Session?)

    fun studentJoin(code: String, studentNumber: String): JoinResult {
        val body = request(
            "POST",
            "/api/student/join",
            JSONObject().put("code", code).put("studentNumber", studentNumber),
            null,
        )
        return JoinResult(
            token = body.str("studentToken"),
            student = Student.parse(body.optJSONObject("student") ?: JSONObject()),
            session = body.optJSONObject("session")?.let(Session::parse),
        )
    }

    fun studentState(token: String): StudentSnapshot =
        StudentSnapshot.parse(request("GET", "/api/student/state", null, token))

    fun studentSubmission(token: String, id: Int): SubmissionDetail =
        SubmissionDetail.parse(request("GET", "/api/student/submissions/$id", null, token))

    fun startExam(token: String, examId: Int): ExamAttempt {
        val body = request("POST", "/api/student/exams/$examId/start", JSONObject(), token)
        return ExamAttempt.parse(body.optJSONObject("attempt") ?: JSONObject())
    }

    fun saveAnswers(token: String, examId: Int, answers: Map<String, Any>) {
        val json = JSONObject()
        answers.forEach { (key, value) -> json.put(key, value) }
        request("POST", "/api/student/attempts/$examId/answers", JSONObject().put("answers", json), token)
    }

    fun reportIntegrity(token: String, examId: Int, eventType: String, clientKey: String) {
        request(
            "POST",
            "/api/student/integrity",
            JSONObject()
                .put("examId", examId)
                .put("eventType", eventType)
                .put("clientKey", clientKey),
            token,
        )
    }

    fun submit(
        token: String,
        refType: String,
        refId: Int,
        answers: Map<String, Any>,
        clientKey: String?,
        text: String? = null,
    ): JSONObject {
        val body = JSONObject().put("refType", refType).put("refId", refId)
        val json = JSONObject()
        answers.forEach { (key, value) -> json.put(key, value) }
        if (answers.isNotEmpty()) body.put("answers", json)
        if (text != null) body.put("text", text)
        if (clientKey != null) body.put("clientKey", clientKey)
        return request("POST", "/api/student/submit", body, token)
    }

    fun leave(token: String) {
        request("POST", "/api/student/leave", JSONObject(), token)
    }

    // --------------------------------------------------------------- transport

    private fun request(method: String, path: String, body: JSONObject?, token: String?): JSONObject {
        val base = cleanBase()
        if (base.isEmpty()) throw ControllerUnreachable("No controller address is set.")
        val connection = try {
            val url = URL(base + path)
            if (url.protocol == "http" && url.host != LEGACY_CLEARtext_HOST) {
                throw ControllerUnreachable("Legacy cleartext access is limited to the local SNTCH controller.")
            }
            require(url.protocol == "http" || url.protocol == "https") { "Unsupported controller transport." }
            connectionOpener(url) as HttpURLConnection
        } catch (error: Exception) {
            if (error is ControllerUnreachable) throw error
            throw ControllerUnreachable("Invalid controller address: $base", error)
        }
        try {
            connection.requestMethod = method
            connection.connectTimeout = 4000
            connection.readTimeout = 8000
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Connection", "close")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (text.isBlank()) {
                if (status in 200..299) return JSONObject()
                throw ApiException("INTERNAL", "The controller returned an empty response.", status)
            }
            val json = try {
                JSONObject(text)
            } catch (error: Exception) {
                throw ApiException("INTERNAL", "The controller returned unreadable data.", status)
            }
            if (status !in 200..299 || !json.optBoolean("ok", status in 200..299)) {
                val error = json.optJSONObject("error")
                throw ApiException(
                    code = error?.optString("code") ?: "INTERNAL",
                    message = error?.optString("message") ?: "The controller rejected the request.",
                    status = status,
                )
            }
            return json
        } catch (error: ApiException) {
            throw error
        } catch (error: IOException) {
            throw ControllerUnreachable("The controller is not reachable.", error)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val LEGACY_CLEARtext_HOST = "192.168.4.1"
    }
}

internal fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
