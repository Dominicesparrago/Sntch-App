package com.sntch.app.ui.teacher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.data.Question
import com.sntch.app.data.toQuestion
import com.sntch.app.data.SubmissionDetail
import com.sntch.app.data.SubmissionEntity
import com.sntch.app.design.EmptyState
import com.sntch.app.design.ErrorState
import com.sntch.app.design.LoadingState
import com.sntch.app.design.Notice
import com.sntch.app.design.PersonRow
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.Radius
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.StatusWord
import com.sntch.app.design.Tone
import com.sntch.app.design.TopBar
import com.sntch.app.design.initialsOf
import com.sntch.app.ui.statusLabel
import com.sntch.app.ui.statusTone
import com.sntch.app.ui.TeacherVm
import com.sntch.app.ui.clockOf
import com.sntch.app.ui.describe

@Composable
fun SubmissionsScreen(
    vm: TeacherVm,
    itemKey: String,
    onBack: () -> Unit,
    onGrade: (Int) -> Unit,
    onV2Grade: (String) -> Unit,
) {
    val items by vm.items.collectAsState(initial = emptyList())
    val students by vm.students.collectAsState(initial = emptyList())
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val item = items.firstOrNull { it.key == itemKey }
    val target = item?.target.orEmpty().ifBlank { vm.section }
    val roster = students.filter { target.isBlank() || it.section == target }

    // Only submissions for this item. HTTPS v2 rows are matched by local item key
    // because the activity record may not have a legacy controller id.
    val scoped = submissions.filter {
        item != null && (
            it.v2ItemKey == item.key ||
                (it.v2ItemKey.isBlank() && it.refType == item.kind && it.refId == item.remoteId)
            )
    }
    fun submissionFor(studentId: Int, name: String): SubmissionEntity? =
        scoped.firstOrNull { it.studentId == studentId } ?: scoped.firstOrNull { it.studentName.equals(name, true) }

    val submitted = roster.count { student -> submissionFor(student.id, student.name) != null }
    val pendingReview = scoped.count { it.refType == "activity" && !it.reviewed && !it.pendingSync }
    val missing = (roster.size - submitted).coerceAtLeast(0)

    ScreenColumn {
        TopBar("Results", onBack)
        Text(item?.title ?: "Submissions", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text(
            "${target.ifBlank { "All sections" }} section. $submitted submitted, $missing not submitted" +
                if (item?.kind == "activity") ", $pendingReview awaiting review." else ".",
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(14.dp))
        if (roster.isEmpty()) {
            EmptyState("No roster for this section", "Import students or choose a section with students.")
            return@ScreenColumn
        }
        TeacherReferenceList {
            roster.forEachIndexed { index, student ->
                val submission = submissionFor(student.id, student.name)
                val pending = submission?.pendingSync == true
                val v2 = submission?.v2ItemKey?.isNotBlank() == true
                val reviewable = v2 || submission?.refType == "activity"
                val status = when {
                    submission == null -> "Not submitted"
                    pending -> "Pending sync"
                    submission.reviewed -> "Reviewed"
                    !reviewable -> "Graded"
                    submission.total > 0 -> "Awaiting review"
                    else -> statusLabel(submission.status)
                }
                TeacherReferenceRow(
                    title = student.name,
                    subtitle = when {
                        submission == null -> "No submission from this student"
                        pending -> "Waiting for the controller to confirm"
                        else -> "${submission.score} of ${submission.total} · ${clockOf(submission.submittedMs)}"
                    },
                    divider = index > 0,
                    end = {
                        StatusWord(
                            status,
                            when {
                                submission == null -> Tone.Danger
                                pending -> Tone.Warn
                                submission.reviewed || !reviewable -> Tone.Forest
                                else -> Tone.Warn
                            },
                        )
                    },
                    onClick = when {
                        submission == null || pending -> null
                        submission.v2ItemKey.isNotBlank() -> ({
                            onV2Grade(submission.key.removePrefix("v2:"))
                        })
                        submission.remoteId > 0 -> ({ onGrade(submission.remoteId) })
                        else -> null
                    },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Notice("This firmware auto-grades multiple choice and identification. Manual points and written feedback are not supported.")
    }
}

@Composable
fun GradeScreen(vm: TeacherVm, submissionId: Int, onBack: () -> Unit) {
    var detail by remember { mutableStateOf<SubmissionDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    fun load() {
        loading = true
        error = null
        vm.loadSubmission(
            submissionId,
            onLoaded = { detail = it; loading = false },
            onFailed = { error = it; loading = false },
        )
    }

    LaunchedEffect(submissionId) { load() }

    ScreenColumn {
        TopBar("Grade answers", onBack)
        when {
            loading -> LoadingState("Fetching the answer sheet…")
            error != null -> ErrorState(error.orEmpty(), onRetry = { load() })
            detail == null -> EmptyState("Submission unavailable", "The controller did not return this submission.")
            else -> {
                val data = detail!!
                val summary = data.summary
                val keyedQuestions by remember(summary.refType, summary.refId) {
                    vm.questions(summary.refType, summary.refId)
                }.collectAsState(initial = emptyList())
                val keysById = keyedQuestions.associate { it.remoteId to it.toQuestion() }
                PersonRow(
                    title = summary.studentName.ifBlank { "Student" },
                    secondary = "${summary.title} · submitted ${clockOf(summary.submittedMs)}",
                    initials = initialsOf(summary.studentName),
                    showDivider = false,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${summary.score} / ${summary.total}",
                        style = SntchType.StatNumber,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("${summary.percent}%", style = SntchType.RowTitle)
                        Text(
                            if (summary.passed) "Passed" else "Not passed",
                            style = SntchType.Secondary.copy(color = if (summary.passed) Sn.Forest else Sn.Danger),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (data.questions.isEmpty()) {
                    EmptyState("No answer sheet", "This item has no questions stored on the controller.")
                }
                data.questions.forEachIndexed { index, question ->
                    AnswerCard(
                        index = index,
                        question = question,
                        answer = data.answers[question.id.toString()].orEmpty(),
                        keyQuestion = keysById[question.id],
                    )
                }
                if (data.text.isNotBlank()) {
                    Text("Written response", style = SntchType.RowTitle)
                    Spacer(Modifier.height(4.dp))
                    Text(data.text, style = SntchType.Secondary)
                    Spacer(Modifier.height(14.dp))
                }
                val reviewable = summary.refType == "activity"
                if (reviewable && !summary.reviewed) {
                    PrimaryButton(
                        "Mark reviewed",
                        onClick = {
                            vm.review(submissionId)
                            detail = data.copy(summary = summary.copy(reviewed = true))
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                } else {
                    StatusWord(if (summary.reviewed) "Reviewed" else "Graded", Tone.Forest)
                    Spacer(Modifier.height(10.dp))
                }
                Notice(
                    if (reviewable) {
                        "Manual scoring and feedback are not supported by this firmware. Marking reviewed tells the controller the answer sheet was checked."
                    } else {
                        "Examinations are graded automatically by the controller. Manual scoring and feedback are not supported by this firmware."
                    },
                )
            }
        }
    }
}

@Composable
private fun AnswerCard(
    index: Int,
    question: Question,
    answer: String,
    keyQuestion: Question?,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .background(Sn.Card, RoundedCornerShape(Radius.Card))
            .border(1.dp, Sn.Line, RoundedCornerShape(Radius.Card))
            .padding(14.dp),
    ) {
        Row {
            Text(
                if (question.isMultipleChoice) "Multiple choice" else "Identification",
                style = SntchType.Secondary.copy(fontWeight = FontWeight.SemiBold, color = Sn.Forest),
            )
            Spacer(Modifier.weight(1f))
            Text("1 pt", style = SntchType.Secondary.copy(fontSize = 12.sp))
        }
        Spacer(Modifier.height(6.dp))
        Text("${index + 1}. ${question.prompt}", style = SntchType.RowTitle)
        Spacer(Modifier.height(8.dp))
        Text(
            "Answer: ${answerText(question, answer)}",
            style = SntchType.Secondary.copy(color = Sn.Body),
        )
        // Answer keys are teacher-authored and cached locally; the controller's
        // submission payload deliberately omits them.
        val key = correctText(keyQuestion ?: question)
        if (key != "—") {
            Spacer(Modifier.height(4.dp))
            Text(
                "Key: $key",
                style = SntchType.Secondary.copy(color = Sn.Forest, fontSize = 12.sp),
            )
        }
    }
}

private fun answerText(question: Question, answer: String): String {
    if (question.isMultipleChoice) {
        val index = answer.toIntOrNull()
        return index?.let { question.options.getOrNull(it) } ?: answer.ifBlank { "Not answered" }
    }
    return answer.ifBlank { "Not answered" }
}

private fun correctText(question: Question): String =
    if (question.isMultipleChoice) {
        question.options.getOrNull(question.correct) ?: "—"
    } else {
        question.keys.joinToString(", ").ifBlank { "—" }
    }

/**
 * Teacher view of a verified HTTPS v2 submission. The bytes and answers are
 * local; the score is computed from the locally cached answer key. The
 * controller holds only the opaque package and its receipt.
 */
@Composable
fun V2SubmissionScreen(vm: TeacherVm, submissionId: String, onBack: () -> Unit) {
    val receipts by vm.v2Receipts.collectAsState(initial = emptyList())
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val receipt = receipts.firstOrNull { it.submissionId == submissionId }
    val merged = submissions.firstOrNull { it.key == "v2:$submissionId" }
    val itemKey = merged?.v2ItemKey.orEmpty()
    val questions by vm.repo.questions(itemKey).collectAsState(initial = emptyList())
    val parsed = remember(receipt?.payloadJson) {
        receipt?.payloadJson?.takeIf { it.isNotBlank() }?.let {
            runCatching { com.sntch.app.data.SubmissionPackage.decode(it.toByteArray()) }.getOrNull()
        }
    }

    ScreenColumn {
        TopBar("Submission", onBack)
        if (receipt == null) {
            EmptyState("Submission unavailable", "Collect submissions from the activity screen first.")
            return@ScreenColumn
        }
        Text(merged?.title ?: "Classroom submission", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text(
            "${receipt.studentName.ifBlank { "Student" }} · ${if (receipt.studentNumber.isBlank()) "no number" else receipt.studentNumber} · ${clockOf(receipt.receivedAtMs)}",
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(12.dp))
        StatusWord(
            when (receipt.state) {
                "acknowledged" -> "Teacher receipt confirmed"
                "delivered" -> "Delivery recorded"
                else -> "Controller persisted"
            },
            if (receipt.state == "acknowledged") Tone.Forest else Tone.Warn,
        )
        if (merged != null && merged.total > 0) {
            Spacer(Modifier.height(10.dp))
            Text("${merged.score} of ${merged.total} pts · ${merged.percent}%", style = SntchType.StatNumber)
        }
        Spacer(Modifier.height(14.dp))
        if (parsed == null) {
            EmptyState("Unreadable package", "The stored bytes are not a supported submission package.")
        } else {
            val ordered = questions.sortedBy { it.position }
            if (ordered.isEmpty() && parsed.text.isBlank()) {
                EmptyState("No answer sheet", "This submission contains no questions or written response.")
            }
            ordered.forEachIndexed { index, question ->
                val answer = parsed.answers[(index + 1).toString()].orEmpty()
                Column(
                    Modifier.fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .background(Sn.Card, RoundedCornerShape(Radius.Card))
                        .border(1.dp, Sn.Line, RoundedCornerShape(Radius.Card))
                        .padding(14.dp),
                ) {
                    Text("${index + 1}. ${question.prompt}", style = SntchType.RowTitle)
                    Spacer(Modifier.height(6.dp))
                    Text("Answer: ${answerText(question.toQuestion(), answer)}", style = SntchType.Secondary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Key: ${correctText(question.toQuestion())}",
                        style = SntchType.Secondary.copy(color = Sn.Forest, fontSize = 12.sp),
                    )
                }
            }
            if (parsed.text.isNotBlank()) {
                Text("Written response", style = SntchType.RowTitle)
                Spacer(Modifier.height(4.dp))
                Text(parsed.text, style = SntchType.Secondary)
                Spacer(Modifier.height(12.dp))
            }
            if (merged != null && !merged.reviewed) {
                PrimaryButton(
                    "Mark reviewed",
                    onClick = { vm.markV2Reviewed(submissionId) },
                )
                Spacer(Modifier.height(10.dp))
            } else {
                StatusWord("Reviewed", Tone.Forest)
                Spacer(Modifier.height(10.dp))
            }
        }
        Notice(
            "The hardware carries the answer package and its receipt only. The score stays on this device; " +
                "release results through the existing classroom results flow.",
        )
    }
}

/** Route target for v2 receipt review; Root should pass the selected submission id. */
@Composable
fun V2GradeScreen(vm: TeacherVm, submissionId: String, onBack: () -> Unit) {
    V2SubmissionScreen(vm, submissionId, onBack)
}
