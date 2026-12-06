package com.sntch.app.ui.teacher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.data.SessionEntity
import com.sntch.app.data.HardwareV2Repository
import com.sntch.app.data.V2ClassroomState
import kotlinx.coroutines.launch
import com.sntch.app.design.ConfirmSheet
import com.sntch.app.design.DestructiveButton
import com.sntch.app.design.EmptyState
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Notice
import com.sntch.app.design.PersonRow
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ProgressLine
import com.sntch.app.design.Radius
import com.sntch.app.design.SnIcons
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SectionLabel
import com.sntch.app.design.SegmentedControl
import com.sntch.app.design.SntchType
import com.sntch.app.design.SntchField
import com.sntch.app.design.Sn
import com.sntch.app.design.Space
import com.sntch.app.design.Stat
import com.sntch.app.design.StatStrip
import com.sntch.app.design.StatusWord
import com.sntch.app.design.Tone
import com.sntch.app.design.TopBar
import com.sntch.app.design.initialsOf
import com.sntch.app.ui.statusLabel
import com.sntch.app.ui.statusTone
import com.sntch.app.ui.QrCode
import com.sntch.app.ui.activityQrPayload
import com.sntch.app.ui.sessionQrPayload
import com.sntch.app.ui.TeacherVm
import com.sntch.app.ui.clockOf
import com.sntch.app.ui.durationText

@Composable
fun LiveSessionsScreen(
    vm: TeacherVm,
    onCreate: () -> Unit,
) {
    val sessions by vm.sessions.collectAsState(initial = emptyList())
    val students by vm.students.collectAsState(initial = emptyList())
    var confirmEnd by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<SessionEntity?>(null) }
    var confirmCancelDeletion by remember { mutableStateOf<Int?>(null) }
    val current = sessions.firstOrNull { it.isOpen } ?: sessions.firstOrNull()
    val earlier = sessions.filter { it.id != current?.id }.take(5)
    LaunchedEffect(Unit) { vm.refreshPendingSessionDeletions() }

    ScreenColumn {
        ScreenHeading("Classrooms", "Live classroom sessions")
        Spacer(Modifier.height(16.dp))
        SectionLabel("Pending session backups")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Recover interrupted deletions before continuing.", Modifier.weight(1f), style = SntchType.Secondary)
            GhostButton("Refresh", onClick = { vm.refreshPendingSessionDeletions() }, small = true)
        }
        ErrorText(vm.sessionDeletionError)
        vm.sessionDeletionNotice?.let { Notice(it) }
        vm.pendingSessionDeletions.forEach { pending ->
            Column(
                Modifier.fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .background(Sn.Card, RoundedCornerShape(Radius.Card))
                    .border(1.dp, Sn.Line, RoundedCornerShape(Radius.Card))
                    .padding(12.dp),
            ) {
                Text(pending.title, style = SntchType.RowTitle)
                Text(
                    buildString {
                        append("Session ${pending.sessionId} · ")
                        append(if (pending.backupPresent) "${pending.backupBytes} backup bytes" else "controller backup unavailable")
                        append(if (pending.localBackupSaved) " · local copy saved" else " · not saved on this device")
                    },
                    style = SntchType.Secondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        "Save backup and finish",
                        onClick = { vm.retrySessionDeletionBackup(pending.sessionId) },
                        enabled = pending.backupPresent && vm.sessionDeletionBusyId == null,
                        loading = vm.sessionDeletionBusyId == pending.sessionId,
                        modifier = Modifier.weight(1f),
                    )
                    GhostButton(
                        "Cancel deletion",
                        onClick = { confirmCancelDeletion = pending.sessionId },
                        enabled = vm.sessionDeletionBusyId == null,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (current == null) {
            EmptyState(
                "No classroom sessions yet",
                "Start a session for a published activity or examination to get a join code.",
                actionLabel = "Start session",
                onAction = onCreate,
            )
            return@ScreenColumn
        }
        val roster = students.filter { current.target.isBlank() || it.section == current.target }
        val joined = roster.count { current.joinedIds().contains(it.id) }
        val tone = when (current.state) {
            "live" -> Tone.Forest
            "paused" -> Tone.Warn
            "ended", "expired" -> Tone.Danger
            else -> Tone.Warn
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .background(Sn.Card, RoundedCornerShape(Radius.Card))
                .border(1.dp, Sn.Line, RoundedCornerShape(Radius.Card))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Current session", style = SntchType.RowTitle)
                Spacer(Modifier.weight(1f))
                StatusWord(statusLabel(current.state), tone)
            }
            Spacer(Modifier.height(6.dp))
            Text(current.title, style = SntchType.Secondary)
            Spacer(Modifier.height(12.dp))
            if (current.state == "ended" || current.state == "expired") {
                Text(
                    "Joined $joined of ${roster.size}. The controller keeps this session in history.",
                    style = SntchType.Secondary,
                )
                if (current.endedMs > 0 && current.startedMs > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text("Ran for ${durationText(current.endedMs - current.startedMs)}", style = SntchType.Secondary)
                }
            } else {
                val activityQr = current.refType == "activity"
                val qrPayload = if (activityQr) {
                    activityQrPayload(current.code)
                } else {
                    sessionQrPayload(current.code)
                }
                Text(
                    if (activityQr) "ACTIVITY QR" else "SESSION QR",
                    style = SntchType.RowTitle,
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(Sn.Ink, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (qrPayload != null) {
                        QrCode(qrPayload, 156.dp)
                    } else {
                        Text("Code unavailable", style = SntchType.Secondary)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    current.code,
                    style = SntchType.Code.copy(fontSize = 22.sp, letterSpacing = 4.sp),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (activityQr) {
                        "Students scan this from Activities after joining the classroom."
                    } else {
                        "Students scan this SESSION QR to join, or enter the reusable code manually."
                    },
                    style = SntchType.Secondary.copy(fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
            if (current.state in setOf("ready", "ended", "expired")) {
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    "Delete session with backup",
                    onClick = { confirmDelete = current },
                    enabled = vm.sessionDeletionBusyId == null,
                )
            }
        }
        StatStrip(
            listOf(
                Stat(joined.toString(), "Joined", joined),
                Stat((roster.size - joined).coerceAtLeast(0).toString(), "Not joined", (roster.size - joined).coerceAtLeast(0)),
            ),
        )
        Spacer(Modifier.height(10.dp))
        ProgressLine(if (roster.isEmpty()) 0f else joined.toFloat() / roster.size)
        SectionLabel("Participants")
        if (roster.isEmpty()) {
            EmptyState("No roster for this section", "Import students to see participants.")
        } else {
            TeacherReferenceList {
                roster.forEachIndexed { index, student ->
                    val joinedSession = current.joinedIds().contains(student.id)
                    TeacherReferenceRow(
                        title = student.name,
                        subtitle = if (joinedSession) "Connected" else "Not joined",
                        divider = index > 0,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        when (current.state) {
            "ready" -> PrimaryButton("Start session", onClick = { vm.sessionAction(current, "start") })
            "live" -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Pause", onClick = { vm.sessionAction(current, "pause") }, modifier = Modifier.weight(1f))
                    DestructiveButton("End session", onClick = { confirmEnd = true }, modifier = Modifier.weight(1f))
                }
            }
            "paused" -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Resume", onClick = { vm.sessionAction(current, "resume") }, modifier = Modifier.weight(1f))
                    DestructiveButton("End session", onClick = { confirmEnd = true }, modifier = Modifier.weight(1f))
                }
            }
            else -> PrimaryButton("Start new session", onClick = onCreate)
        }
        if (earlier.isNotEmpty()) {
            SectionLabel("Earlier sessions")
            TeacherReferenceList {
                earlier.forEachIndexed { index, session ->
                    Column(Modifier.fillMaxWidth()) {
                        TeacherReferenceRow(
                            title = session.title,
                            subtitle = "${statusLabel(session.state)} · ${clockOf(session.createdMs)} · ${session.joinedIds().size} joined",
                            divider = index > 0,
                        )
                        if (session.state in setOf("ready", "ended", "expired")) {
                            GhostButton(
                                "Delete with backup",
                                onClick = { confirmDelete = session },
                                enabled = vm.sessionDeletionBusyId == null,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "The controller owns the join code and session clock. Pause, resume and end are queued until it confirms them.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }

    ConfirmSheet(
        visible = confirmEnd,
        title = "End session",
        message = "Connected students are disconnected. Submitted answers and results are kept.",
        confirmLabel = "End session",
        destructive = true,
        onConfirm = {
            confirmEnd = false
            current?.let { vm.sessionAction(it, "end") }
        },
        onDismiss = { confirmEnd = false },
    )

    val deletionTarget = confirmDelete
    if (deletionTarget != null) {
        ConfirmSheet(
            visible = true,
            title = "Save backup and delete session?",
            message = "The controller backup will be saved on this device before deletion is acknowledged. If the backup cannot be saved, deletion is cancelled. Keep this phone’s local backup.",
            confirmLabel = "Save backup and delete",
            destructive = true,
            onConfirm = {
                confirmDelete = null
                vm.deleteSessionWithBackup(deletionTarget) {
                    vm.refreshPendingSessionDeletions()
                }
            },
            onDismiss = { confirmDelete = null },
        )
    }
    val cancelTarget = confirmCancelDeletion
    if (cancelTarget != null) {
        ConfirmSheet(
            visible = true,
            title = "Cancel session deletion?",
            message = "The controller will restore the session. Any backup already saved on this phone will be kept.",
            confirmLabel = "Restore session",
            onConfirm = {
                confirmCancelDeletion = null
                vm.cancelSessionDeletion(cancelTarget)
            },
            onDismiss = { confirmCancelDeletion = null },
        )
    }
}

@Composable
fun SessionsScreen(
    repo: HardwareV2Repository,
    onClassroom: (String) -> Unit,
    onHardware: () -> Unit,
    onLiveSessions: () -> Unit,
) {
    var state by remember { mutableStateOf<V2ClassroomState?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var classroomName by remember { mutableStateOf("") }
    var creatingClassroom by remember { mutableStateOf(false) }
    var refreshId by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        loading = true
        error = null
        refreshId += 1
    }

    LaunchedEffect(repo, refreshId) {
        loading = true
        try {
            state = repo.classroomState()
            error = null
        } catch (failure: Exception) {
            error = failure.message ?: "Classrooms could not be loaded."
        } finally {
            loading = false
        }
    }

    ScreenColumn {
        ScreenHeading("Classrooms")
        if (loading) {
            Notice("Loading saved classrooms from the controller…")
        } else if (state == null) {
            EmptyState(
                "Classrooms unavailable",
                error ?: "Connect and pair this teacher device with the controller to load its classrooms.",
                actionLabel = "Connect hardware",
                onAction = onHardware,
            )
            GhostButton("Retry", onClick = { refresh() }, enabled = !busy)
        } else {
            error?.let { Notice(it) }
            val current = state
            if (current == null || current.classrooms.isEmpty()) {
                EmptyState("No saved classrooms yet", "Create a classroom on the connected controller.")
            } else {
                TeacherReferenceList {
                    current.classrooms.forEachIndexed { index, classroom ->
                        TeacherReferenceRow(
                            title = classroom.name,
                            subtitle = "${classroom.code} · ${
                                if (current.autoApprove) "Automatic approval" else "Manual approval"
                            }",
                            divider = index > 0,
                            onClick = { onClassroom(classroom.id) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            if ((state?.classrooms?.size ?: 0) < 4) {
                if (!creatingClassroom) {
                    PrimaryButton("New classroom", onClick = { creatingClassroom = true })
                } else {
                    SntchField(
                        "Classroom name",
                        classroomName,
                        { classroomName = it; error = null },
                        placeholder = "Grade 9 Science",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        GhostButton(
                            "Cancel",
                            onClick = { creatingClassroom = false; classroomName = "" },
                            modifier = Modifier.weight(1f),
                        )
                        PrimaryButton(
                            "Create",
                            onClick = {
                                val requestedName = classroomName.trim()
                                if (requestedName.isNotEmpty() && !busy) {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        try {
                                            val created = repo.createClassroom(requestedName)
                                            repo.openClassroom(created.id)
                                            classroomName = ""
                                            creatingClassroom = false
                                            onClassroom(created.id)
                                        } catch (failure: Exception) {
                                            error = failure.message ?: "Classroom could not be created."
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            },
                            enabled = !busy && classroomName.isNotBlank(),
                            loading = busy,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                Notice("This controller supports up to four saved classrooms.")
            }
            GhostButton("Refresh classrooms", onClick = { refresh() }, enabled = !busy)
            GhostButton("Live activity sessions", onClick = onLiveSessions)
            GhostButton("Manage controller", onClick = onHardware)
        }
    }
}

@Composable
fun CreateSessionScreen(
    vm: TeacherVm,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onLearning: () -> Unit,
) {
    val items by vm.items.collectAsState(initial = emptyList())
    val students by vm.students.collectAsState(initial = emptyList())
    val sections = com.sntch.app.ui.sectionsOf(students)
    val published = items.filter { it.remoteId > 0 && it.status == "active" }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var minutes by remember { mutableStateOf(1) }
    val durations = listOf(15, 30, 45, 60)
    val selected = published.firstOrNull { it.key == selectedKey }

    ScreenColumn {
        TopBar("New session", onBack)
        Spacer(Modifier.height(6.dp))
        Text("Start a session", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text("Choose a published item. The controller issues the join code.", style = SntchType.Subtitle)
        Spacer(Modifier.height(12.dp))
        if (published.isEmpty()) {
            EmptyState(
                "No published work",
                "Publish an activity or examination before starting a session.",
                actionLabel = "Go to Learning",
                onAction = onLearning,
            )
        } else {
            published.forEach { item ->
                val active = item.key == selectedKey
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .background(if (active) Sn.AnswerSurface else Sn.Card, RoundedCornerShape(Radius.Card))
                        .border(if (active) 2.dp else 1.dp, if (active) Sn.Emerald else Sn.Line, RoundedCornerShape(Radius.Card))
                        .clickable { selectedKey = item.key }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = SntchType.RowTitle)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${if (item.kind == "exam") "Examination" else "Activity"} · ${item.target.ifBlank { "all sections" }}",
                            style = SntchType.Secondary,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .size(20.dp)
                            .background(if (active) Sn.Forest else Sn.Card, CircleShape)
                            .border(2.dp, if (active) Sn.Forest else Sn.Line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (active) {
                            Icon(
                                SnIcons.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            SectionLabel("Duration")
            SegmentedControl(durations.map { "$it min" }, minutes, { minutes = it })
            Spacer(Modifier.height(16.dp))
            ErrorText(vm.error)
            PrimaryButton(
                "Create session",
                onClick = {
                    selected?.let { item ->
                        vm.createSession(item.kind, item.remoteId, durations[minutes])
                        onDone()
                    }
                },
                enabled = selected != null && !vm.busy,
                loading = vm.busy,
            )
        }
        Spacer(Modifier.height(12.dp))
        Notice("Only one open session per item is allowed by the controller. Starting another item ends the previous one on the controller.")
    }
}
