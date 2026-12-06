package com.sntch.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parses payloads captured from the running controller
 * (docs/PROTOCOL.md, android/app/src/test/resources/controller).
 * A renamed or retyped field fails here instead of producing an empty screen.
 */
class WireFixtureTest {

    private fun fixture(name: String): JSONObject {
        val stream = javaClass.classLoader?.getResourceAsStream("controller/$name")
        assertNotNull("missing fixture $name", stream)
        return JSONObject(stream!!.bufferedReader().use { it.readText() })
    }

    @Test
    fun healthKeepsDeviceIdentityAndCounts() {
        val health = Health.parse(fixture("health.json"), latencyMs = 12)
        assertEquals("SNTCH-SIM", health.name)
        assertEquals("0.1.0-host-sim", health.firmware)
        assertEquals("SNTCH-EXAM", health.ssid)
        assertEquals(2, health.students)
        assertEquals(2, health.activeSessions)
        assertEquals(200_000L, health.freeHeap)
        assertEquals(12, health.latencyMs)
    }

    @Test
    fun teacherSnapshotParsesRosterItemsSessionsAndResults() {
        val snapshot = TeacherSnapshot.parse(fixture("teacher_state.json"), latencyMs = 8, nowMs = 1_000)

        assertEquals(2, snapshot.students.size)
        assertEquals("Ana Cruz", snapshot.students.first().name)
        assertEquals("001", snapshot.students.first().number)

        // Activities and exams share one list; the kind keeps the endpoints apart.
        assertEquals(1, snapshot.activities.size)
        val exam = snapshot.activities.first()
        assertEquals("exam:1", exam.key)
        assertTrue(exam.isExam)
        assertEquals("active", exam.status)
        assertEquals(10, exam.durationMin)
        assertEquals(2, exam.questions.size)

        val mc = exam.questions[0]
        assertTrue(mc.isMultipleChoice)
        assertEquals("Multiple choice", mc.label)
        assertEquals(0, mc.correct)
        assertEquals(listOf("Light", "Sound"), mc.options)

        val text = exam.questions[1]
        assertTrue(text.isText)
        assertEquals("Identification", text.label)
        assertEquals(listOf("Oxygen", "O2"), text.keys)

        val session = snapshot.sessions.single()
        assertTrue(session.code.startsWith("SNT-"))
        assertEquals(4, session.code.length - "SNT-".length)
        assertEquals("live", session.state)
        assertTrue(session.isOpen)
        assertTrue(session.isLive)
        assertEquals(listOf(1), session.joined)

        val submission = snapshot.submissions.single()
        assertEquals("graded", submission.status)
        assertEquals(2, submission.score)
        assertEquals(2, submission.total)
        assertEquals(100, submission.percent)
        assertTrue(submission.passed)
        // Exam submissions stay "graded"; only activities become "reviewed".
        assertFalse(submission.reviewed)

        assertNotNull(snapshot.device)
        assertEquals("SNTCH-SIM", snapshot.device!!.name)
        assertEquals(6, snapshot.events.size)

        assertTrue(snapshot.showCorrect)
    }

    @Test
    fun studentSnapshotParsesWorkSessionAndResults() {
        val snapshot = StudentSnapshot.parse(fixture("student_state.json"))

        assertEquals("Ana Cruz", snapshot.me.name)
        assertEquals("9-A", snapshot.me.section)
        assertNull(snapshot.activeAttempt)

        val work = snapshot.availableWork.single()
        assertEquals("exam:1", work.key)
        assertEquals("exam", work.kind)
        assertEquals(2, work.questionCount)
        assertTrue(work.submitted)

        val session = snapshot.session
        assertNotNull(session)
        assertTrue(session!!.code.startsWith("SNT-"))
        assertTrue(session.isOpen)

        assertEquals(1, snapshot.submissions.size)
        assertEquals("graded", snapshot.submissions.first().status)
        assertTrue(snapshot.showCorrect)
    }

    @Test
    fun examStartParsesAttemptWithoutAnswerKeys() {
        val json = fixture("exam_start.json")
        val attempt = ExamAttempt.parse(json.getJSONObject("attempt"))

        assertEquals(1, attempt.examId)
        assertEquals("Photosynthesis check", attempt.title)
        assertEquals(600, attempt.remainingSec)
        assertEquals(2, attempt.questions.size)
        assertTrue(attempt.answers.isEmpty())
        // The controller must not leak the key before submission.
        assertEquals(-1, attempt.questions[0].correct)
        assertTrue(attempt.questions[0].keys.isEmpty())
    }

    @Test
    fun studentSubmissionDetailParsesAnswersAndVisibleKeys() {
        val detail = SubmissionDetail.parse(fixture("student_submission.json"))

        assertEquals("0", detail.answers["1"])
        assertEquals("oxygen", detail.answers["2"])
        assertEquals("graded", detail.summary.status)
        assertEquals(2, detail.summary.score)
        assertTrue(detail.answersVisible)
        assertEquals(2, detail.questions.size)
        assertEquals(0, detail.questions[0].correct)
        assertEquals(listOf("Oxygen", "O2"), detail.questions[1].keys)
    }

    @Test
    fun teacherSubmissionDetailDefaultsKeysToVisible() {
        val detail = SubmissionDetail.parse(fixture("teacher_submission.json"))
        assertTrue(detail.answersVisible)
        assertEquals("oxygen", detail.answers["2"])
        assertEquals(2, detail.questions.size)
    }

    @Test
    fun activitySubmissionWaitsForReviewAndThenIsMarkedReviewed() {
        val pending = SubmissionDetail.parse(fixture("activity_submission_pending.json"))
        assertEquals("pending", pending.summary.status)
        // "pending" on the controller means "waiting for the teacher", not
        // "waiting to sync". Only the local pending-sync flag means that.
        assertFalse(pending.summary.reviewed)
        assertEquals("activity", pending.summary.refType)
        assertEquals(0, pending.summary.total)

        val reviewed = SubmissionDetail.parse(fixture("activity_submission_reviewed.json"))
        assertEquals("reviewed", reviewed.summary.status)
        assertTrue(reviewed.summary.reviewed)
    }

    @Test
    fun teacherSnapshotAfterReviewKeepsTheReviewedStatus() {
        val snapshot = TeacherSnapshot.parse(fixture("teacher_state_after_review.json"), latencyMs = 8, nowMs = 1_000)
        val activity = snapshot.submissions.single { it.refType == "activity" }
        assertEquals("reviewed", activity.status)
        assertTrue(activity.reviewed)
        val exam = snapshot.submissions.single { it.refType == "exam" }
        assertEquals("graded", exam.status)
        assertFalse(exam.reviewed)
    }

    @Test
    fun missingFieldsFallBackWithoutInventingData() {
        val empty = JSONObject()

        assertEquals("", Student.parse(empty).name)
        assertEquals("mc", Question.parse(empty).type)
        assertEquals(-1, Question.parse(empty).correct)

        val item = Item.parse(empty)
        assertEquals("activity", item.kind)
        assertEquals("draft", item.status)
        assertEquals(0, item.questionCount)

        val session = Session.parse(empty)
        assertEquals("ready", session.state)
        // A session without a state is treated as ready, not as live.
        assertTrue(session.isOpen)
        assertFalse(session.isLive)

        val detail = SubmissionDetail.parse(empty)
        assertTrue(detail.answers.isEmpty())
        assertTrue(detail.questions.isEmpty())
        assertTrue(detail.answersVisible)
    }

    @Test
    fun itemWithoutKindInfersExamFromDuration() {
        val exam = Item.parse(JSONObject().put("id", 4).put("title", "Quiz").put("durationMin", 15))
        assertEquals("exam", exam.kind)
        assertEquals("exam:4", exam.key)

        val activity = Item.parse(JSONObject().put("id", 5).put("title", "Worksheet"))
        assertEquals("activity", activity.kind)
    }
}
