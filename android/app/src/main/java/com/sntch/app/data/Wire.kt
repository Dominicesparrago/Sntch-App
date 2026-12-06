package com.sntch.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Wire models for the controller protocol (docs/PROTOCOL.md).
 * Parsing never invents data: missing fields fall back to empty values and the
 * UI renders the absence explicitly.
 */

internal fun JSONObject.str(key: String, fallback: String = ""): String =
    if (!has(key) || isNull(key)) fallback else optString(key, fallback)

internal fun JSONObject.num(key: String, fallback: Int = 0): Int =
    if (!has(key) || isNull(key)) fallback else optInt(key, fallback)

internal fun JSONObject.bool(key: String, fallback: Boolean = false): Boolean =
    if (!has(key) || isNull(key)) fallback else optBoolean(key, fallback)

internal fun JSONObject.long(key: String, fallback: Long = 0L): Long =
    if (!has(key) || isNull(key)) fallback else optLong(key, fallback)

internal fun JSONObject.array(key: String): JSONArray = optJSONArray(key) ?: JSONArray()

internal fun JSONArray.objects(): List<JSONObject> =
    (0 until length()).mapNotNull { optJSONObject(it) }

internal fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }

data class Student(
    val id: Int,
    val number: String,
    val name: String,
    val section: String,
    val email: String = "",
) {
    companion object {
        fun parse(json: JSONObject) = Student(
            id = json.num("id"),
            number = json.str("number"),
            name = json.str("name"),
            section = json.str("section"),
            email = json.str("email"),
        )
    }
}

data class Question(
    val id: Int,
    val type: String,
    val prompt: String,
    val options: List<String> = emptyList(),
    val correct: Int = -1,
    val keys: List<String> = emptyList(),
) {
    val isMultipleChoice: Boolean get() = type == "mc"
    val isText: Boolean get() = type == "text"

    /** The prototype's four types map onto the controller's two graded shapes. */
    val label: String
        get() = when {
            type == "mc" && options.size == 2 && options.first().equals("True", true) -> "True or false"
            type == "mc" -> "Multiple choice"
            type == "text" -> "Identification"
            else -> type.ifBlank { "Question" }
        }

    companion object {
        fun parse(json: JSONObject) = Question(
            id = json.num("id"),
            type = json.str("type", "mc"),
            prompt = json.str("prompt"),
            options = json.array("options").strings(),
            correct = json.num("correct", -1),
            keys = json.array("keys").strings(),
        )
    }
}

data class Item(
    val id: Int,
    val kind: String, // "exam" | "activity"
    val title: String,
    val description: String = "",
    val instructions: String = "",
    val target: String = "",
    val status: String = "draft",
    val durationMin: Int = 0,
    val passingPct: Int = 0,
    val questionCount: Int = 0,
    val questions: List<Question> = emptyList(),
) {
    val key: String get() = "$kind:$id"
    val isExam: Boolean get() = kind == "exam"

    companion object {
        fun parse(json: JSONObject): Item {
            val kind = json.str("kind", if (json.has("durationMin")) "exam" else "activity")
            return Item(
                id = json.num("id"),
                kind = kind,
                title = json.str("title"),
                description = json.str("description"),
                instructions = json.str("instructions"),
                target = json.str("target"),
                status = json.str("status", "draft"),
                durationMin = json.num("durationMin"),
                passingPct = json.num("passingPct"),
                questionCount = json.num("questionCount"),
                questions = json.array("questions").objects().map(Question::parse),
            )
        }
    }
}

data class AttendanceMark(val studentId: Int, val status: String)

data class AttendanceDay(
    val date: String,
    val section: String,
    val marks: List<AttendanceMark>,
) {
    companion object {
        fun parse(json: JSONObject) = AttendanceDay(
            date = json.str("date"),
            section = json.str("section"),
            marks = json.array("marks").objects().map {
                AttendanceMark(it.num("studentId"), it.str("status", "unmarked"))
            },
        )
    }
}

data class Session(
    val id: Int,
    val code: String,
    val refType: String,
    val refId: Int,
    val title: String,
    val target: String,
    val state: String,
    val expiresInSec: Int,
    val createdMs: Long,
    val startedMs: Long,
    val endedMs: Long,
    val joined: List<Int>,
    val itemStatus: String,
) {
    val isOpen: Boolean get() = state == "live" || state == "paused" || state == "ready"
    val isLive: Boolean get() = state == "live"

    companion object {
        fun parse(json: JSONObject) = Session(
            id = json.num("id"),
            code = json.str("code"),
            refType = json.str("refType"),
            refId = json.num("refId"),
            title = json.str("title"),
            target = json.str("target"),
            state = json.str("state", "ready"),
            expiresInSec = json.num("expiresInSec"),
            createdMs = json.long("createdMs"),
            startedMs = json.long("startedMs"),
            endedMs = json.long("endedMs"),
            joined = json.array("joined").let { array -> (0 until array.length()).map { array.optInt(it) } },
            itemStatus = json.str("itemStatus"),
        )
    }
}

data class SubmissionSummary(
    val id: Int,
    val refType: String,
    val refId: Int,
    val sessionId: Int,
    val studentId: Int,
    val studentName: String,
    val title: String,
    val status: String,
    val score: Int,
    val total: Int,
    val percent: Int,
    val passed: Boolean,
    val timeout: Boolean,
    val submittedMs: Long,
    val reviewed: Boolean = false,
) {
    companion object {
        fun parse(json: JSONObject) = SubmissionSummary(
            id = json.num("id"),
            refType = json.str("refType"),
            refId = json.num("refId"),
            sessionId = json.num("sessionId"),
            studentId = json.num("studentId"),
            studentName = json.str("studentName"),
            title = json.str("title"),
            status = json.str("status"),
            score = json.num("score"),
            total = json.num("total"),
            percent = json.num("percent"),
            passed = json.bool("passed"),
            timeout = json.bool("timeout"),
            submittedMs = json.long("submittedMs"),
            reviewed = json.str("status") == "reviewed",
        )
    }
}

/** A submission with its answer sheet, fetched on demand. */
data class SubmissionDetail(
    val summary: SubmissionSummary,
    val questions: List<Question>,
    val answers: Map<String, String>,
    val text: String,
    val answersVisible: Boolean,
) {
    companion object {
        fun parse(json: JSONObject): SubmissionDetail {
            val answerMap = mutableMapOf<String, String>()
            val answers = json.optJSONObject("answers")
            if (answers != null) {
                answers.keys().forEach { k ->
                    val value = answers.opt(k)
                    answerMap[k] = when (value) {
                        is Int -> value.toString()
                        is JSONObject -> value.optString("text")
                        is String -> value
                        else -> value?.toString().orEmpty()
                    }
                }
            }
            return SubmissionDetail(
                summary = SubmissionSummary.parse(json),
                questions = json.array("questions").objects().map(Question::parse),
                answers = answerMap,
                text = json.str("text"),
                answersVisible = json.bool("answersVisible", true),
            )
        }
    }
}

data class EventEntry(val atMs: Long, val text: String, val tone: String) {
    companion object {
        fun parse(json: JSONObject) = EventEntry(
            atMs = json.long("atMs"),
            text = json.str("text"),
            tone = json.str("tone", "info"),
        )
    }
}

data class DeviceStatus(
    val firmware: String = "",
    val name: String = "",
    val ip: String = "",
    val ssid: String = "",
    val uptimeMs: Long = 0,
    val students: Int = 0,
    val openSessions: Int = 0,
    val storageUsed: Long = 0,
    val storageTotal: Long = 0,
    val freeHeap: Long = 0,
    val storageError: Boolean = false,
    val latencyMs: Int = 0,
    val lastSyncMs: Long = 0,
) {
    companion object {
        fun parse(json: JSONObject, latencyMs: Int, lastSyncMs: Long): DeviceStatus {
            // /api/teacher/state nests the same block under "device".
            val d = json.optJSONObject("device") ?: json
            return DeviceStatus(
                firmware = d.str("firmware"),
                name = d.str("name", d.str("deviceName")),
                ip = d.str("ip"),
                ssid = d.str("ssid"),
                uptimeMs = d.long("uptimeMs"),
                students = d.num("students"),
                openSessions = d.num("openSessions"),
                storageUsed = d.long("storageUsed"),
                storageTotal = d.long("storageTotal"),
                freeHeap = d.long("freeHeap"),
                storageError = d.bool("storageError"),
                latencyMs = latencyMs,
                lastSyncMs = lastSyncMs,
            )
        }
    }
}

data class Health(
    val name: String,
    val firmware: String,
    val ssid: String,
    val students: Int,
    val activeSessions: Int,
    val uptimeMs: Long,
    val storageUsed: Long,
    val storageTotal: Long,
    val freeHeap: Long,
    val latencyMs: Int,
    val apClients: Int?,
    val apMaxClients: Int?,
) {
    companion object {
        fun parse(json: JSONObject, latencyMs: Int) = Health(
            name = json.str("deviceName", json.str("name")),
            firmware = json.str("firmware"),
            ssid = json.str("ssid"),
            students = json.num("students"),
            activeSessions = json.num("activeSessions"),
            uptimeMs = json.long("uptimeMs"),
            storageUsed = json.long("storageUsed"),
            storageTotal = json.long("storageTotal"),
            freeHeap = json.long("freeHeap"),
            latencyMs = latencyMs,
            apClients = if (json.has("apClients")) json.num("apClients") else null,
            apMaxClients = if (json.has("apMaxClients")) json.num("apMaxClients") else null,
        )
    }
}

data class TeacherSnapshot(
    val students: List<Student>,
    val activities: List<Item>,
    val sessions: List<Session>,
    val attendance: List<AttendanceDay>,
    val submissions: List<SubmissionSummary>,
    val events: List<EventEntry>,
    val device: DeviceStatus?,
    val showCorrect: Boolean,
) {
    companion object {
        fun parse(json: JSONObject, latencyMs: Int, nowMs: Long): TeacherSnapshot {
            // Activities and examinations share one list in the app; the kind
            // distinguishes them for endpoints and labels.
            val items = buildList {
                json.array("activities").objects().forEach { add(Item.parse(it)) }
                json.array("exams").objects().forEach { add(Item.parse(it)) }
            }
            val settings = json.optJSONObject("settings")
            return TeacherSnapshot(
                students = json.array("students").objects().map(Student::parse),
                activities = items,
                sessions = json.array("sessions").objects().map(Session::parse),
                attendance = json.array("attendance").objects().map(AttendanceDay::parse),
                submissions = json.array("submissions").objects().map(SubmissionSummary::parse),
                events = json.array("events").objects().map(EventEntry::parse),
                device = json.optJSONObject("device")?.let { DeviceStatus.parse(it, latencyMs, nowMs) },
                showCorrect = settings?.bool("showCorrect", true) ?: true,
            )
        }
    }
}

data class AvailableWork(
    val id: Int,
    val kind: String,
    val title: String,
    val instructions: String,
    val durationMin: Int,
    val passingPct: Int,
    val questionCount: Int,
    val status: String,
    val submitted: Boolean,
) {
    val key: String get() = "$kind:$id"

    companion object {
        fun parse(json: JSONObject) = AvailableWork(
            id = json.num("id"),
            kind = json.str("kind", "exam"),
            title = json.str("title"),
            instructions = json.str("instructions"),
            durationMin = json.num("durationMin"),
            passingPct = json.num("passingPct"),
            questionCount = json.num("questionCount"),
            status = json.str("status"),
            submitted = json.bool("submitted"),
        )
    }
}

data class StudentSnapshot(
    val me: Student,
    val session: Session?,
    val availableWork: List<AvailableWork>,
    val submissions: List<SubmissionSummary>,
    val activeAttempt: ExamAttempt?,
    val showCorrect: Boolean,
) {
    companion object {
        fun parse(json: JSONObject) = StudentSnapshot(
            me = Student.parse(json.optJSONObject("me") ?: JSONObject()),
            session = json.optJSONObject("session")?.let(Session::parse),
            availableWork = json.array("availableWork").objects().map(AvailableWork::parse),
            submissions = json.array("mySubmissions").objects().map(SubmissionSummary::parse),
            activeAttempt = json.optJSONObject("activeAttempt")?.let(ExamAttempt::parse),
            showCorrect = json.optJSONObject("resultsPolicy")?.bool("showCorrect", true) ?: true,
        )
    }
}

data class ExamAttempt(
    val examId: Int,
    val title: String,
    val durationMin: Int,
    val passingPct: Int,
    val remainingSec: Int,
    val questions: List<Question>,
    val answers: Map<String, String>,
) {
    companion object {
        fun parse(json: JSONObject): ExamAttempt {
            val answers = mutableMapOf<String, String>()
            json.optJSONObject("answers")?.keys()?.forEach { key ->
                val value = json.optJSONObject("answers")?.opt(key)
                answers[key] = when (value) {
                    is Int -> value.toString()
                    is String -> value
                    else -> value?.toString().orEmpty()
                }
            }
            return ExamAttempt(
                examId = json.num("examId"),
                title = json.str("title"),
                durationMin = json.num("durationMin"),
                passingPct = json.num("passingPct"),
                remainingSec = json.num("remainingSec"),
                questions = json.array("questions").objects().map(Question::parse),
                answers = answers,
            )
        }
    }
}

/** A roster entry as sent to POST /api/teacher/students. */
data class RosterEntry(val number: String, val name: String, val section: String, val email: String = "")
