package com.sntch.app.ui.student

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.data.Question
import com.sntch.app.data.SubmissionDetail
import com.sntch.app.data.SubmissionEntity
import com.sntch.app.data.WorkEntity
import com.sntch.app.design.ConfirmSheet
import com.sntch.app.design.ConnectionCard
import com.sntch.app.design.ConnectionKind
import com.sntch.app.design.ErrorState
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GlassSurface
import com.sntch.app.design.GhostButton
import com.sntch.app.design.LoadingState
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.SntchField
import com.sntch.app.design.Sn
import com.sntch.app.ui.CameraQrPreview
import com.sntch.app.ui.QrScannerFrame
import com.sntch.app.ui.parseActivityAccessQr
import com.sntch.app.ui.resolveAssignedActivityQr
import com.sntch.app.ui.statusLabel
import com.sntch.app.ui.StudentVm
import com.sntch.app.ui.clockOf
import com.sntch.app.ui.countdownText
import com.sntch.app.ui.linkUi
import com.sntch.app.ui.percentOf
import com.sntch.app.ui.wordCount
import androidx.core.content.ContextCompat
import org.json.JSONObject

@Composable
fun StudentHomeScreen(
    vm: StudentVm,
    controllerUrl: String,
    onWorkItem: (WorkEntity) -> Unit,
    onResults: () -> Unit,
    onProfile: () -> Unit,
    onJoin: (() -> Unit)? = null,
    onScan: (() -> Unit)? = null,
    onActivities: (() -> Unit)? = null,
    onReceipt: ((String) -> Unit)? = null,
    onClassroom: (() -> Unit)? = null,
    onNotifications: (() -> Unit)? = null,
) {
    val work by vm.work.collectAsState(initial = null)
    val unread by vm.unreadNotifications.collectAsState(initial = 0)
    val sessions by vm.sessions.collectAsState(initial = emptyList())
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val link by vm.link.collectAsState()
    val linkStage by vm.linkStage.collectAsState()
    val connection = linkUi(link, controllerUrl, linkStage, retrying = vm.retryingLink)
    val connected = link.state == com.sntch.app.data.LinkState.Connected
    val session = sessions.firstOrNull { it.code.equals(vm.prefs.studentSessionCode, ignoreCase = true) }
    val registered = vm.prefs.studentToken.isNotBlank() && vm.prefs.studentSessionCode.isNotBlank()
    val assignedWork = if (registered) work.orEmpty() else emptyList()
    val mine = studentSubmissions(vm, submissions)
    val results = mine.filter { it.remoteId > 0 && !it.pendingSync && it.total > 0 }.take(3)
    var classroomDetails by rememberSaveable { mutableStateOf(false) }

    StudentView {
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudentAvatar(vm.studentName, onClick = onProfile)
            Column(Modifier.weight(1f)) {
                Text("Student", style = StudentHelp)
                Text("Hi, ${vm.firstName}", style = StudentHeading)
            }
            com.sntch.app.design.NotificationBell(unread, onClick = { onNotifications?.invoke() })
        }
        GlassSurface(padding = 20.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(18.dp)
                        .background(if (registered) Sn.Emerald.copy(alpha = .2f) else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(10.dp).background(if (registered) Sn.Emerald else Color(0xFF7C8F89), CircleShape))
                }
                Text(
                    if (registered) "Classroom joined" else "No classroom yet",
                    style = StudentPrompt.copy(fontSize = 19.sp, lineHeight = 22.8.sp),
                )
            }
            Text(
                when {
                    registered && !connected -> "Working offline. Saved classroom activities remain available on this device."
                    registered -> "Your classroom is listed below."
                    else -> "Scan your teacher’s classroom QR, or enter the session code."
                },
                style = StudentHelp,
            )
            if (onScan != null) PrimaryButton("Scan QR code", onClick = onScan)
            if (connection.kind != ConnectionKind.Connected && (registered || onScan == null)) {
                Text(connection.title, style = StudentPrompt)
                Text(connection.detail, style = StudentHelp)
                connection.retryLabel?.let { GhostButton("Retry connection", onClick = vm::retryLink) }
            }
        }
        if (registered) {
            StudentSection("Classrooms")
            StudentList {
                StudentRow(
                    session?.title ?: "Classroom ${vm.prefs.studentSessionCode}",
                    subtitle = if (connected) "Joined" else "Joined · Offline",
                    onClick = onClassroom ?: { classroomDetails = true },
                )
            }
        }
        StudentSection("Activity access")
        if (registered && work == null) {
            LoadingState("Loading activities saved on this device…")
        } else if (assignedWork.isEmpty() && registered && !connected) {
            com.sntch.app.design.Notice("Activities are not synced yet. Reconnect to your classroom to check for new work.")
        } else if (assignedWork.isEmpty()) {
            StudentEmpty("No activities yet", "Activities from your teacher appear here after you join a classroom.")
        } else {
            StudentList {
                assignedWork.forEachIndexed { index, item ->
                    StudentWorkRow(item, mine, divider = index > 0, onWorkItem = onWorkItem, onReceipt = onReceipt)
                }
            }
        }
        if (results.isNotEmpty()) {
            StudentSection("Latest results")
            StudentList {
                results.forEachIndexed { index, result ->
                    StudentRow(result.title, "Scored", "${result.score} pts", divider = index > 0, onClick = onResults)
                }
            }
        }
    }

    com.sntch.app.design.SntchSheet(visible = classroomDetails, onDismiss = { classroomDetails = false }) {
        Text(session?.title ?: "Classroom", style = StudentPrompt)
        Spacer(Modifier.height(12.dp))
        StudentList {
            StudentRow("Session code", value = vm.prefs.studentSessionCode)
            StudentRow("Status", value = session?.let { statusLabel(it.state) } ?: "Joined", divider = true)
        }
        Spacer(Modifier.height(14.dp))
        GhostButton("Close", onClick = { classroomDetails = false })
    }
}

@Composable
fun StudentClassroomScreen(
    vm: StudentVm,
    onBack: () -> Unit,
    onWorkItem: (WorkEntity) -> Unit,
    onReceipt: (String) -> Unit,
) {
    val sessions by vm.sessions.collectAsState(initial = emptyList())
    val work by vm.work.collectAsState(initial = emptyList())
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val code = vm.prefs.studentSessionCode
    val session = sessions.firstOrNull { it.code.equals(code, ignoreCase = true) }

    StudentView(bottom = 56.dp) {
        StudentTop("Home", onBack)
        if (code.isBlank() || vm.prefs.studentToken.isBlank()) {
            StudentEmpty("No classroom yet", "Enter the session code shown by your teacher.", Modifier.weight(1f))
            return@StudentView
        }
        StudentHeader(session?.title ?: "Classroom")
        StudentList {
            StudentRow("Session code", "Use this code or the classroom QR to join.", code)
            StudentRow("Your status", "You are in this classroom.", "Joined", divider = true)
        }
        StudentSection("Assigned activities")
        if (work.isEmpty()) {
            StudentEmpty("No activities yet", "Activities from your teacher appear here.")
        } else {
            val mine = studentSubmissions(vm, submissions)
            StudentList {
                work.forEachIndexed { index, item ->
                    StudentWorkRow(item, mine, divider = index > 0, onWorkItem = onWorkItem, onReceipt = onReceipt)
                }
            }
        }
    }
}

@Composable
fun MyWorkScreen(
    vm: StudentVm,
    onWorkItem: (WorkEntity) -> Unit,
    onReceipt: (String) -> Unit,
    onV2Activities: (() -> Unit)? = null,
) {
    val work by vm.work.collectAsState(initial = emptyList())
    val sessions by vm.sessions.collectAsState(initial = emptyList())
    val drafts by vm.drafts.collectAsState(initial = emptyList())
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val mine = studentSubmissions(vm, submissions)
    val assigned = if (vm.prefs.studentToken.isNotBlank()) work else emptyList()
    val context = LocalContext.current
    var scanningActivity by rememberSaveable { mutableStateOf(false) }
    var activityScanError by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        if (granted) scanningActivity = true else activityScanError = "Camera access is off. Open assigned activities from the list."
    }

    BackHandler(enabled = scanningActivity) { scanningActivity = false }
    if (scanningActivity) {
        StudentView {
            StudentTop("Scan ACTIVITY QR", onBack = { scanningActivity = false })
            StudentHeader(
                "Access an assigned activity",
                "This QR opens work already assigned to your signed-in student profile.",
            )
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(Sn.Ink),
            ) {
                if (cameraGranted) {
                    CameraQrPreview(
                        onCode = { raw ->
                            ContextCompat.getMainExecutor(context).execute {
                                if (scanningActivity) {
                                    val item = resolveAssignedActivityQr(
                                        raw = raw,
                                        sessions = sessions,
                                        work = work,
                                        studentId = vm.prefs.studentId,
                                    )
                                    if (item == null) {
                                        activityScanError = if (parseActivityAccessQr(raw) == null) {
                                            "That is not an ACTIVITY QR. SESSION codes are for classroom admission."
                                        } else {
                                            "No matching assigned activity is available for this signed-in student."
                                        }
                                    } else {
                                        scanningActivity = false
                                        activityScanError = null
                                        onWorkItem(item)
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                QrScannerFrame(cameraGranted, Modifier.fillMaxSize())
            }
            Text(activityScanError ?: "Scan the ACTIVITY QR for an assigned activity.", style = StudentHelp)
            if (!cameraGranted) {
                PrimaryButton("Allow camera", onClick = { cameraPermission.launch(Manifest.permission.CAMERA) })
            }
            GhostButton("Cancel", onClick = { scanningActivity = false })
        }
        return
    }

    StudentView {
        StudentHeader("Activities", "Assigned by your teacher. Answer offline, then submit.")
        if (vm.prefs.studentToken.isNotBlank()) {
            GhostButton("Scan ACTIVITY QR", onClick = {
                activityScanError = null
                cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                if (cameraGranted) scanningActivity = true
                else cameraPermission.launch(Manifest.permission.CAMERA)
            })
        }
        activityScanError?.let { ErrorText(it) }
        onV2Activities?.let { openV2 ->
            GhostButton("HTTPS classroom activities", onClick = openV2)
        }
        if (assigned.isEmpty()) {
            StudentEmpty(
                "No activities yet",
                "Activities from your teacher appear here after you join their classroom.",
                modifier = Modifier.weight(1f),
            )
        } else {
            StudentList {
                assigned.forEachIndexed { index, item ->
                    StudentWorkRow(item, mine, index > 0, drafts.any { it.itemKey == item.key }, onWorkItem, onReceipt)
                }
            }
        }
    }
}

@Composable
private fun StudentWorkRow(
    item: WorkEntity,
    submissions: List<SubmissionEntity>,
    divider: Boolean,
    started: Boolean = false,
    onWorkItem: (WorkEntity) -> Unit,
    onReceipt: ((String) -> Unit)?,
) {
    val submission = submissions.firstOrNull { it.refType == item.kind && it.refId == item.remoteId }
    val open = !item.submitted && submission == null
    val action = when {
        open -> ({ onWorkItem(item) })
        submission != null && onReceipt != null -> ({ onReceipt(submission.key) })
        else -> null
    }
    val summary = when {
        submission?.pendingSync == true -> "Saved on this device · Pending sync"
        submission != null || item.submitted -> "Submitted"
        started -> "In progress"
        item.kind == "exam" -> "${item.questionCount} questions · ${item.durationMin} minutes"
        else -> "Written response"
    }
    StudentRow(item.title, summary, divider = divider, onClick = action)
}

private fun studentSubmissions(vm: StudentVm, submissions: List<SubmissionEntity>): List<SubmissionEntity> =
    submissions.filter { vm.prefs.studentId > 0 && it.studentId == vm.prefs.studentId }
        .groupBy { it.refType to it.refId }
        .map { (_, rows) -> rows.firstOrNull { !it.pendingSync } ?: rows.first() }
        .sortedByDescending { it.submittedMs }

@Composable
fun ActivityInstructionsScreen(
    vm: StudentVm,
    itemKey: String,
    onBack: () -> Unit,
    onBegin: (String) -> Unit,
) {
    val items by vm.work.collectAsState(initial = emptyList())
    val item = items.firstOrNull { it.key == itemKey }
    var activityRulesAccepted by remember(itemKey) { mutableStateOf(false) }
    var examRulesAccepted by remember(itemKey) { mutableStateOf(false) }
    val startFooter: (@Composable () -> Unit)? =
        if (item != null && (item.kind != "exam" || item.questionCount > 0)) {
            {
                PrimaryButton(
                    if (item.kind == "exam") "Start exam" else "Start activity",
                    onClick = { onBegin(itemKey) },
                    enabled = if (item.kind == "exam") examRulesAccepted else activityRulesAccepted,
                )
            }
        } else {
            null
        }
    StudentView(bottom = 56.dp, footer = startFooter) {
        StudentTop(if (item?.kind == "exam") "Exam mode" else "Activity", onBack)
        if (item == null) {
            StudentEmpty("Activity not available", "The controller no longer offers this activity.", Modifier.weight(1f))
            return@StudentView
        }
        StudentHeader(
            item.title,
            if (item.kind == "exam") "Read before you start" else "${item.questionCount} questions",
        )
        if (item.kind == "exam") {
            StudentList {
                StudentRow("Stay in the activity", value = "Leaving is recorded")
                StudentRow("Timer", value = "Starts when you begin", divider = true)
                StudentRow("Autosave", value = "Answers save as you go", divider = true)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = examRulesAccepted,
                        role = Role.Checkbox,
                        onValueChange = { examRulesAccepted = it },
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = examRulesAccepted, onCheckedChange = null)
                Text("I understand the exam rules.", style = StudentHelp)
            }
            if (item.instructions.isNotBlank()) Text(item.instructions, style = StudentHelp)
            if (item.questionCount == 0) {
                StudentEmpty("Nothing to answer yet", "Your teacher has not added questions yet.")
            }
        } else {
            StudentList {
                StudentRow("Rules", value = "Answer, then submit")
            }
            if (item.instructions.isNotBlank()) Text(item.instructions, style = StudentHelp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = activityRulesAccepted,
                        role = Role.Checkbox,
                        onValueChange = { activityRulesAccepted = it },
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = activityRulesAccepted, onCheckedChange = null)
                Text("I have read and understand the rules.", style = StudentHelp)
            }
            Text(
                "Answers are saved as you move between questions. Your teacher confirms receipt after you submit.",
                style = StudentHelp,
            )
        }
    }
}

@Composable
fun QuestionScreen(
    vm: StudentVm,
    itemKey: String,
    onBack: () -> Unit,
    onReview: (String) -> Unit,
) {
    val work by vm.work.collectAsState(initial = emptyList())
    val item = work.firstOrNull { it.key == itemKey }
    var index by rememberSaveable(itemKey) { mutableIntStateOf(0) }
    val attempt = vm.attempt
    val activeExamId = item?.remoteId?.takeIf { item.kind == "exam" }
    ExamIntegrityGuard(activeExamId)
    val examQuestions = vm.attempt?.questions.orEmpty()
    val examIndex = index.coerceIn(0, (examQuestions.lastIndex).coerceAtLeast(0))
    val answeringFooter: (@Composable () -> Unit)? = when {
        item == null || vm.busy -> null
        item.kind == "activity" -> ({
            PrimaryButton("Review", onClick = { onReview(item.key) })
        })
        examQuestions.isEmpty() -> null
        else -> ({
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (examIndex > 0) {
                    GhostButton(
                        "Previous",
                        onClick = {
                            vm.autosave()
                            index = examIndex - 1
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                PrimaryButton(
                    if (examIndex < examQuestions.lastIndex) "Next" else "Review",
                    onClick = {
                        vm.autosave()
                        if (examIndex < examQuestions.lastIndex) index = examIndex + 1 else onReview(item.key)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        })
    }

    BackHandler(enabled = activeExamId != null) {
        vm.reportIntegrity("navigation_attempt")
    }

    LaunchedEffect(itemKey, item?.remoteId) {
        val current = item ?: return@LaunchedEffect
        vm.preview = false
        if (current.kind == "exam") {
            if (attempt?.examId != current.remoteId) {
                vm.openExam(current.remoteId) { loaded -> vm.loadDraftInto(current.key, loaded) }
            }
        } else {
            vm.openActivity(current.key, current.instructions)
        }
    }

    StudentView(bottom = 56.dp, footer = answeringFooter) {
        StudentTop("Question") {
            if (activeExamId == null) onBack() else vm.reportIntegrity("navigation_attempt")
        }
        if (item == null) {
            StudentEmpty("Activity not available", "The controller no longer offers this activity.", Modifier.weight(1f))
            return@StudentView
        }
        if (vm.busy) {
            LoadingState("Opening from the controller…")
            return@StudentView
        }
        vm.error?.let { ErrorText(it) }
        if (item.kind == "activity") {
            Text("Question 1 of 1 · Written response", style = StudentHelp)
            StudentProgress(1, 0)
            Text(item.instructions.ifBlank { item.title }, style = StudentPrompt)
            SntchField(
                label = "Your answer",
                value = vm.activityText,
                onValueChange = { vm.setActivityText(item.key, it) },
                placeholder = "Write your answer",
                singleLine = false,
                minLines = 7,
            )
            Text("${wordCount(vm.activityText)} words · Draft saved on this device", style = StudentHelp)
            return@StudentView
        }

        val questions = attempt?.questions.orEmpty()
        if (questions.isEmpty()) {
            if (vm.error != null) {
                ErrorState(vm.error.orEmpty(), onRetry = { vm.openExam(item.remoteId) { vm.loadDraftInto(item.key, it) } })
            } else {
                StudentEmpty("Nothing to answer yet", "Your teacher has not added questions yet.", Modifier.weight(1f))
            }
            return@StudentView
        }
        val safeIndex = index.coerceIn(0, questions.lastIndex)
        val question = questions[safeIndex]
        val selected = vm.answers[question.id.toString()]
        Text("Question ${safeIndex + 1} of ${questions.size} · ${question.label}", style = StudentHelp)
        StudentProgress(questions.size, safeIndex)
        Text(question.prompt, style = StudentPrompt)
        if (question.isMultipleChoice) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                question.options.forEachIndexed { optionIndex, option ->
                    StudentChoice(
                        option,
                        selected = selected?.toString() == optionIndex.toString(),
                        onClick = { vm.setAnswer(question.id, optionIndex, item.key) },
                    )
                }
            }
        } else {
            SntchField(
                label = "Your answer",
                value = (selected as? String).orEmpty(),
                onValueChange = { vm.setAnswer(question.id, it, item.key) },
                placeholder = "",
            )
        }
        attempt?.remainingSec?.takeIf { it > 0 }?.let { seconds ->
            Text("${countdownText(seconds)} remaining · Controller clock", style = StudentHelp.copy(color = Sn.WarnText))
        }
        Text("Answers save as you go. Leaving this timed examination is reported to the controller.", style = StudentHelp)
    }
}

@Composable
fun ReviewScreen(
    vm: StudentVm,
    itemKey: String,
    onBack: () -> Unit,
    onQuestion: (String) -> Unit,
    onSubmitted: (String) -> Unit,
) {
    val work by vm.work.collectAsState(initial = emptyList())
    val item = work.firstOrNull { it.key == itemKey }
    var confirm by remember { mutableStateOf(false) }
    val questions = vm.attempt?.questions.orEmpty()
    val activeExamId = item?.remoteId?.takeIf { item.kind == "exam" }
    ExamIntegrityGuard(activeExamId)

    LaunchedEffect(itemKey) {
        val current = item ?: return@LaunchedEffect
        if (current.kind == "exam" && vm.attempt?.examId != current.remoteId) {
            vm.openExam(current.remoteId) { loaded -> vm.loadDraftInto(current.key, loaded) }
        }
    }

    val submitFooter: (@Composable () -> Unit)? = if (item != null) {
        {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                vm.error?.let { ErrorText(it) }
                PrimaryButton(
                    "Submit activity",
                    onClick = { confirm = true },
                    enabled = !vm.busy,
                    loading = vm.busy,
                )
            }
        }
    } else {
        null
    }

    StudentView(bottom = 56.dp, footer = submitFooter) {
        StudentTop("Review", onBack)
        if (item == null) {
            StudentEmpty("Activity not available", "The controller no longer offers this activity.", Modifier.weight(1f))
            return@StudentView
        }
        StudentHeader("Review your answers", "Submitted answers cannot be changed.")
        if (item.kind == "exam") {
            if (questions.isEmpty()) {
                StudentEmpty("Nothing to review", "Open the examination again to load its questions.")
            } else {
                StudentList {
                    questions.forEachIndexed { index, question ->
                        val raw = vm.answers[question.id.toString()]?.toString().orEmpty()
                        StudentRow(
                            title = "${index + 1}. ${question.prompt}",
                            subtitle = resultAnswerText(question, raw),
                            divider = index > 0,
                            onClick = { onQuestion(item.key) },
                        )
                    }
                }
            }
        } else {
            StudentList {
                StudentRow("1. Your response", subtitle = vm.activityText.ifBlank { "No answer" })
            }
        }
    }

    ConfirmSheet(
        visible = confirm,
        title = if (item?.kind == "exam") "Submit examination" else "Submit response",
        message = "You cannot change your answers after you submit. If the controller is offline, the app queues your submission on this device.",
        confirmLabel = "Submit",
        onConfirm = {
            confirm = false
            val current = item ?: return@ConfirmSheet
            if (current.kind == "exam") {
                vm.submitExam(current) { clientKey -> onSubmitted(clientKey) }
            } else {
                vm.submitActivity(current) { clientKey -> onSubmitted(clientKey) }
            }
        },
        onDismiss = { confirm = false },
    )
}

@Composable
private fun ExamIntegrityGuard(examId: Int?) {
    val activity = LocalContext.current as? Activity

    DisposableEffect(activity, examId) {
        if (examId == null) {
            onDispose { }
        } else {
            val window = activity?.window
            val alreadySecure = window != null &&
                (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose {
                if (!alreadySecure) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}

@Composable
fun ReceiptScreen(vm: StudentVm, receiptKey: String, onBackToWork: () -> Unit) {
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val owned = submissions.filter { vm.prefs.studentId > 0 && it.studentId == vm.prefs.studentId }
    var refType by rememberSaveable(receiptKey) { mutableStateOf<String?>(null) }
    var refId by rememberSaveable(receiptKey) { mutableIntStateOf(0) }
    val exact = owned.firstOrNull { it.key == receiptKey || it.remoteId.toString() == receiptKey }
    LaunchedEffect(exact) {
        if (exact != null) {
            refType = exact.refType
            refId = exact.refId
        }
    }
    // Sync replaces the queued client key with the controller's key.
    val submission = exact ?: owned.firstOrNull { it.refType == refType && it.refId == refId && !it.pendingSync }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    val saved = submission?.pendingSync == true

    if (saved) {
        StudentView(
            bottom = 56.dp,
            footer = { PrimaryButton("Done", onClick = onBackToWork) },
        ) {
            StudentHeader("Saved on this device", "Your answers are safe")
            Box(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(88.dp).border(1.dp, Sn.Emerald, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✓", style = StudentHeading.copy(fontSize = 42.sp, color = Sn.Emerald))
                }
            }
            StudentList {
                StudentRow("Status", value = "Waiting to send")
            }
            Text(
                "Your answers will sync when the classroom controller is reachable.",
                style = StudentHelp,
            )
            if (submission != null) {
                androidx.compose.foundation.layout.Box(
                    Modifier.clickable(onClickLabel = "Open submission receipt", role = androidx.compose.ui.semantics.Role.Button) {
                        showDetails = true
                    }.padding(12.dp),
                ) {
                    Text("View receipt", style = StudentHelp.copy(color = Sn.Forest))
                }
            }
        }
    } else {
        StudentView(bottom = 56.dp) {
            Column(
                Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                if (submission != null) com.sntch.app.design.Mascot(132.dp)
                Text(
                    if (submission == null) "Receipt not available" else "Submitted",
                    style = StudentPrompt,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Text(
                    if (submission == null) {
                        "The submission receipt could not be found on this device."
                    } else {
                        "The classroom controller received your answers. Scores appear here after grading."
                    },
                    style = StudentHelp.copy(fontSize = 17.sp, lineHeight = 23.8.sp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                GhostButton("Back to activities", onClick = onBackToWork)
                if (submission != null) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.clickable(onClickLabel = "Open submission receipt", role = androidx.compose.ui.semantics.Role.Button) {
                            showDetails = true
                        }.padding(12.dp),
                    ) {
                        Text("View receipt", style = StudentHelp.copy(color = Sn.Forest))
                    }
                }
            }
        }
    }

    if (submission != null) {
        com.sntch.app.design.SntchSheet(visible = showDetails, onDismiss = { showDetails = false }) {
            Text(submission.title.ifBlank { "Submission receipt" }, style = StudentPrompt)
            Spacer(Modifier.height(12.dp))
            StudentList {
                StudentRow("Receipt", value = receiptKey.take(8).uppercase())
                StudentRow("Submitted", value = clockOf(submission.submittedMs), divider = true)
                val answered = runCatching { JSONObject(submission.answersJson).length() }.getOrDefault(0)
                if (submission.refType == "exam") StudentRow("Questions answered", value = answered.toString(), divider = true)
                StudentRow("Controller", value = if (saved) "Pending sync" else "Received", divider = true)
            }
            Spacer(Modifier.height(14.dp))
            GhostButton("Close", onClick = { showDetails = false })
        }
    }
}

@Composable
fun ResultsScreen(vm: StudentVm, onOpenResult: (String) -> Unit) {
    val stored by vm.submissions.collectAsState(initial = emptyList())
    val submissions = studentSubmissions(vm, stored)

    StudentView {
        StudentHeader("Results", "Released scores and feedback.")
        if (submissions.isEmpty()) {
            StudentEmpty(
                "Your results will appear here",
                "Results appear after your teacher reviews and releases them.",
                Modifier.weight(1f),
            )
        } else {
            StudentList {
                submissions.forEachIndexed { index, submission ->
                    val detail: (() -> Unit)? = if (submission.remoteId > 0 && !submission.pendingSync) {
                        { onOpenResult(submission.key) }
                    } else null
                    StudentRow(
                        title = submission.title,
                        subtitle = when {
                            submission.pendingSync -> "Pending sync"
                            submission.total > 0 -> statusLabel(submission.status)
                            else -> "Awaiting evaluation"
                        },
                        value = if (!submission.pendingSync && submission.total > 0) {
                            "${submission.score} of ${submission.total} pts"
                        } else "—",
                        divider = index > 0,
                        onClick = detail,
                    )
                }
            }
        }
    }
}

@Composable
fun StudentProfileScreen(
    vm: StudentVm,
    controllerUrl: String,
    onSignedOut: () -> Unit,
    localProfile: com.sntch.app.data.LocalProfile? = null,
    onChangePasscode: (() -> Unit)? = null,
) {
    val sessions by vm.sessions.collectAsState(initial = emptyList())
    val link by vm.link.collectAsState()
    val linkStage by vm.linkStage.collectAsState()
    var confirmSignOut by remember { mutableStateOf(false) }
    var showConnection by remember { mutableStateOf(false) }
    val session = sessions.firstOrNull { it.code.equals(vm.prefs.studentSessionCode, ignoreCase = true) }
    val name = localProfile?.fullName ?: vm.studentName.ifBlank { "Student" }

    StudentView {
        StudentHeader(name, "Student profile")
        StudentList {
            StudentRow("School ID", value = localProfile?.academicId ?: vm.studentNumber.ifBlank { "Not set" })
            localProfile?.let { profile ->
                StudentRow("School email", value = profile.schoolEmail, divider = true)
                if (profile.program.isNotBlank()) StudentRow("Course", value = profile.program, divider = true)
                if (profile.yearLevel.isNotBlank()) StudentRow("Year", value = profile.yearLevel, divider = true)
            }
            StudentRow("Section", value = (localProfile?.section ?: vm.section).ifBlank { "Not set" }, divider = true)
            StudentRow("Profile image", value = if (localProfile?.profileImagePath == null) "Initials" else "Saved image", divider = true)
            StudentRow("Connection status", divider = true, onClick = { showConnection = true })
        }
        if (onChangePasscode != null) GhostButton("Change passcode", onClick = onChangePasscode)
        GhostButton("Sign out", onClick = { confirmSignOut = true })
    }

    com.sntch.app.design.SntchSheet(visible = showConnection, onDismiss = { showConnection = false }) {
        Text("Connection status", style = StudentPrompt)
        Spacer(Modifier.height(12.dp))
        ConnectionCard(linkUi(link, controllerUrl, linkStage, retrying = vm.retryingLink), onRetry = vm::retryLink)
        Spacer(Modifier.height(12.dp))
        StudentList {
            StudentRow("Classroom", value = controllerUrl)
            StudentRow("Session", value = session?.let { "${it.title}, ${statusLabel(it.state)}" } ?: "Not in a session", divider = true)
        }
        Spacer(Modifier.height(14.dp))
        GhostButton("Close", onClick = { showConnection = false })
    }

    ConfirmSheet(
        visible = confirmSignOut,
        title = "Sign out",
        message = "Unsubmitted answers stay saved on this device.",
        confirmLabel = "Sign out",
        onConfirm = {
            confirmSignOut = false
            vm.signOut()
            onSignedOut()
        },
        onDismiss = { confirmSignOut = false },
    )
}

@Composable
fun SubmittedResultScreen(vm: StudentVm, submissionKey: String, onBack: () -> Unit) {
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val submission = submissions.firstOrNull {
        vm.prefs.studentId > 0 && it.studentId == vm.prefs.studentId && it.key == submissionKey
    }
    var detail by remember { mutableStateOf<SubmissionDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    fun load() {
        val remoteId = submission?.remoteId ?: 0
        if (remoteId <= 0) {
            loading = false
            return
        }
        loading = true
        error = null
        vm.loadSubmission(
            remoteId,
            onLoaded = { detail = it; loading = false },
            onFailed = { error = it; loading = false },
        )
    }

    LaunchedEffect(submissionKey, submission?.remoteId) { load() }

    StudentView(bottom = 56.dp) {
        StudentTop("Result", onBack)
        if (submission == null) {
            StudentEmpty("Result not found", "The controller no longer lists this submission. Refresh Results.", Modifier.weight(1f))
            return@StudentView
        }
        StudentHeader(
            submission.title,
            when {
                submission.pendingSync -> "Waiting for the controller to confirm this submission."
                submission.total > 0 -> "Graded by the controller · ${clockOf(submission.submittedMs)}"
                else -> "${statusLabel(submission.status)} · ${clockOf(submission.submittedMs)}"
            },
        )
        StudentList {
            StudentRow("Score", value = if (submission.total > 0) "${submission.score} of ${submission.total} pts" else "—")
            if (submission.total > 0) {
                StudentRow(
                    "Percent",
                    value = "${percentOf(submission.score, submission.total)}%",
                    divider = true,
                )
            }
        }
        when {
            submission.pendingSync || submission.remoteId <= 0 -> {
                Text("Saved on this device. The answer sheet appears after the controller receives it.", style = StudentHelp)
            }
            loading -> LoadingState("Loading your answers…")
            error != null -> ErrorState(error.orEmpty(), onRetry = { load() })
            detail == null -> StudentEmpty("No answer sheet", "The controller returned a score without answers.")
            else -> {
                val data = requireNotNull(detail)
                if (!data.answersVisible) {
                    Text("Answer review is off for this class. The controller returns the score only.", style = StudentHelp)
                }
                if (data.text.isNotBlank()) {
                    StudentSection("Your response")
                    StudentList { StudentRow(data.text) }
                }
                if (data.questions.isEmpty()) {
                    if (data.text.isBlank() && data.answersVisible) {
                        StudentEmpty("No answers stored", "This submission has no answer sheet on the controller.")
                    }
                } else {
                    StudentSection("Answers")
                    StudentList {
                        data.questions.forEachIndexed { index, question ->
                            val raw = data.answers[question.id.toString()].orEmpty()
                            val key = if (data.answersVisible) resultKeyText(question) else ""
                            StudentRow(
                                "${index + 1}. ${question.prompt}",
                                subtitle = buildString {
                                    append("Your answer: ${resultAnswerText(question, raw)}")
                                    if (key.isNotBlank()) append("\nKey: $key")
                                },
                                divider = index > 0,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun resultAnswerText(question: Question, raw: String): String {
    if (question.isMultipleChoice) {
        val index = raw.toIntOrNull()
        return index?.let { question.options.getOrNull(it) } ?: raw.ifBlank { "Not answered" }
    }
    return raw.ifBlank { "Not answered" }
}

private fun resultKeyText(question: Question): String =
    if (question.isMultipleChoice) {
        question.options.getOrNull(question.correct).orEmpty()
    } else {
        question.keys.joinToString(", ")
    }
