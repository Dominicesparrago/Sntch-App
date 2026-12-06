package com.sntch.app.ui.teacher

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.data.AttendanceEntity
import com.sntch.app.data.ConnectionStage
import com.sntch.app.data.LinkState
import com.sntch.app.data.StudentEntity
import com.sntch.app.design.AttendancePicker
import com.sntch.app.design.ConnectionKind
import com.sntch.app.design.EmptyState
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.GlassSurface
import com.sntch.app.design.Hairline
import com.sntch.app.design.LoadingState
import com.sntch.app.design.Notice
import com.sntch.app.design.NotificationBell
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ProgressLine
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.SectionTabs
import com.sntch.app.design.SmallButton
import com.sntch.app.design.Sn
import com.sntch.app.design.SntchSheet
import com.sntch.app.design.SntchType
import com.sntch.app.design.StatusText
import com.sntch.app.design.Tone
import com.sntch.app.design.WeeklyBars
import com.sntch.app.ui.TeacherVm
import com.sntch.app.ui.linkUi
import com.sntch.app.ui.prettyDateToday
import com.sntch.app.ui.sectionsOf
import com.sntch.app.ui.statusLabel
import com.sntch.app.ui.teacherDisplayName
import com.sntch.app.ui.todayIso
import com.sntch.app.ui.weekdayShort

@Composable
fun TeacherHomeScreen(
    vm: TeacherVm,
    controllerUrl: String,
    onAttendance: () -> Unit,
    onLearning: () -> Unit,
    onSessions: () -> Unit,
    onSubmissions: () -> Unit,
    onAccount: () -> Unit,
    onHardware: (() -> Unit)? = null,
    onClassroom: (() -> Unit)? = null,
    onCreateActivity: (() -> Unit)? = null,
    onNotifications: (() -> Unit)? = null,
    onAiAssistant: (() -> Unit)? = null,
    onHardwareScan: (() -> Unit)? = onHardware,
    onHardwareWifi: (() -> Unit)? = onHardware,
) {
    val sessions by vm.sessions.collectAsState(initial = null)
    val items by vm.items.collectAsState(initial = null)
    val runs by vm.v2Runs.collectAsState(initial = emptyList())
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val unread by vm.unreadNotifications.collectAsState(initial = 0)
    val link by vm.link.collectAsState()
    val linkStage by vm.linkStage.collectAsState()
    val connection = linkUi(link, controllerUrl, linkStage, retrying = vm.retryingLink)
    val hardwareConnected = connection.kind == ConnectionKind.Connected
    val needsConnection = connection.kind == ConnectionKind.Offline && when (link.stage) {
        ConnectionStage.Unavailable, ConnectionStage.WifiUnavailable, ConnectionStage.ReachabilityFailed -> true
        else -> false
    }
    val currentClassroom = sessions?.let { saved ->
        saved.firstOrNull { it.state == "live" } ?: saved.firstOrNull { it.isOpen } ?: saved.firstOrNull()
    }
    val activeActivity = items?.let { saved ->
        val now = System.currentTimeMillis()
        val distributed = runs.asSequence()
            .filter { it.state == "distributed" && it.deadlineAtMs > now }
            .firstNotNullOfOrNull { run ->
                saved.firstOrNull { item -> item.key == run.itemKey && item.status != "completed" }
            }
        val assigned = saved.filter { it.status == "active" }
        distributed ?: assigned.firstOrNull {
            it.remoteId == currentClassroom?.refId && it.kind == currentClassroom?.refType
        } ?: assigned.firstOrNull()
    }
    val pendingWrites = submissions.count { it.pendingSync }
    val pendingGrading = submissions.count { it.refType == "activity" && !it.reviewed && !it.pendingSync }
    var panel by rememberSaveable { mutableStateOf("") }

    ScreenColumn {
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier.size(52.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF34D399), Sn.Forest)))
                    .clickable(role = Role.Button, onClickLabel = "Open teacher profile", onClick = onAccount),
                contentAlignment = Alignment.Center,
            ) {
                Text(vm.initials, style = SntchType.RowTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Sn.Bg))
            }
            Column(Modifier.weight(1f)) {
                Text("Teacher", style = SntchType.Secondary)
                Text("Hi, ${teacherDisplayName(vm.email).substringBefore(' ')}", style = SntchType.PageTitle)
            }
            if (pendingGrading > 0) {
                Box(
                    Modifier.sizeIn(minWidth = 30.dp, minHeight = 30.dp)
                        .background(Sn.Emerald, CircleShape)
                        .semantics { contentDescription = "$pendingGrading submissions waiting for review" }
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(pendingGrading.toString(), style = SntchType.RowTitle) }
            }
            NotificationBell(unread, onClick = { onNotifications?.invoke() })
        }

        TeacherHomeHardwareCard(
            connected = hardwareConnected,
            title = when {
                hardwareConnected && link.roleAuthenticated -> "Hardware connected"
                needsConnection -> "No hardware connected"
                else -> connection.title
            },
            description = when {
                hardwareConnected && link.roleAuthenticated -> "Open a classroom to run a session."
                needsConnection && onHardwareScan != null -> "Connect your SNTCH device with the CONTROL QR."
                else -> connection.detail
            },
            onHardware = onHardware,
            onScan = onHardwareScan,
            onWifi = onHardwareWifi,
            retrying = vm.retryingLink,
            onRetry = { vm.retryLink() },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TeacherQuickAction("Classroom", "M4 7h16v12H4zM8 7V4h8v3") { panel = "classroom" }
            TeacherQuickAction("Activity", "M6 4h12v16H6zM9 9h6M9 13h6") { panel = "activity" }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Current classroom", style = SntchType.SectionLabel)
            when {
                sessions == null -> LoadingState("Loading saved classrooms…")
                currentClassroom == null -> TeacherReferenceList {
                    TeacherReferenceRow(
                        "No classroom yet",
                        if (link.state == LinkState.Connected) {
                            "Open a classroom session to get a code students can use to join."
                        } else {
                            "Reconnect to the controller to check for saved sessions."
                        },
                    )
                }
                else -> TeacherReferenceList {
                    val sessionStatus = if (currentClassroom.state == "live") {
                        "Session open"
                    } else {
                        statusLabel(currentClassroom.state)
                    }
                    TeacherReferenceRow(
                        currentClassroom.title.ifBlank { "Session ${currentClassroom.code}" },
                        "${currentClassroom.code} · $sessionStatus · ${currentClassroom.joinedIds().size} joined",
                        onClick = onSessions,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Active activity", style = SntchType.SectionLabel)
            when {
                items == null -> LoadingState("Loading saved activities…")
                activeActivity == null -> TeacherReferenceList {
                    TeacherReferenceRow("No active activity", "Assign an activity to a classroom to start.")
                }
                else -> TeacherReferenceList {
                    val count = activeActivity.questionCount
                    val questionCount = if (count == 1) "1 question" else "$count questions"
                    TeacherReferenceRow(
                        activeActivity.title,
                        "Assigned · $questionCount",
                        onClick = onLearning,
                    )
                }
            }
        }

        TeacherReferenceList {
            TeacherReferenceRow("All classrooms and activities", onClick = { panel = "browse" })
        }

        if (pendingGrading > 0 || pendingWrites > 0) {
            Text("Needs attention", style = SntchType.SectionLabel)
            TeacherReferenceList {
                if (pendingGrading > 0) {
                    TeacherReferenceRow(
                        "$pendingGrading submissions need review",
                        "Open activities to review submissions",
                        onClick = onSubmissions,
                    )
                }
                if (pendingWrites > 0) {
                    TeacherReferenceRow(
                        "$pendingWrites changes waiting to sync",
                        divider = pendingGrading > 0,
                        onClick = onSubmissions,
                    )
                }
            }
        }
    }

    SntchSheet(panel.isNotEmpty(), onDismiss = { panel = "" }) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (panel) {
                "classroom" -> {
                    Text("Classroom", style = SntchType.SheetTitle)
                    PrimaryButton("Classroom sessions", onClick = { panel = ""; onSessions() })
                    if (onClassroom != null) GhostButton("Classroom roster", onClick = { panel = ""; onClassroom() })
                    GhostButton("Take attendance", onClick = { panel = ""; onAttendance() })
                }
                "activity" -> {
                    Text("Activity", style = SntchType.SheetTitle)
                    PrimaryButton("New activity", onClick = { panel = ""; (onCreateActivity ?: onLearning)() })
                    GhostButton("View activities", onClick = { panel = ""; onLearning() })
                }
                "browse" -> {
                    Text("Classrooms and activities", style = SntchType.SheetTitle)
                    PrimaryButton("View classroom sessions", onClick = { panel = ""; onSessions() })
                    GhostButton("View activities", onClick = { panel = ""; onLearning() })
                }
                "ai" -> {
                    Text("AI Activity Assistant", style = SntchType.SheetTitle)
                    Notice("AI-assisted drafting is unavailable in this build.")
                    GhostButton("Create manually", onClick = { panel = ""; (onCreateActivity ?: onLearning)() })
                }
            }
        }
    }
}

@Composable
private fun TeacherHomeHardwareCard(
    connected: Boolean,
    title: String,
    description: String,
    onHardware: (() -> Unit)?,
    onScan: (() -> Unit)?,
    onWifi: (() -> Unit)?,
    retrying: Boolean,
    onRetry: () -> Unit,
) {
    GlassSurface {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier.size(18.dp).background(
                        if (connected) Sn.Emerald.copy(alpha = 0.20f) else Color.Transparent,
                        CircleShape,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(10.dp).background(
                            if (connected) Sn.Emerald else Color(0xFF7C8F89),
                            CircleShape,
                        ),
                    )
                }
                Text(title, style = SntchType.RowTitle.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold))
            }
            Text(description, style = SntchType.Secondary)
            if (connected && onHardware != null) {
                PrimaryButton("Hardware controls", onClick = onHardware)
            } else if (!connected && onScan != null) {
                PrimaryButton("Scan CONTROL QR", onClick = onScan)
                GhostButton("Retry connection", onClick = onRetry, enabled = !retrying)
            } else {
                PrimaryButton("Check connection", onClick = onRetry, enabled = !retrying, loading = retrying)
            }
            if (!connected && onWifi != null) {
                GhostButton(if (onScan != null) "Use Wi-Fi if QR fails" else "Use Wi-Fi", onClick = onWifi)
            }
        }
    }
}

@Composable
private fun AttendanceWeekCard(records: List<AttendanceEntity>) {
    // Only dates the controller actually reported: no placeholder bars.
    val byDate = records.filter { it.status != "unmarked" }
        .groupBy { it.date }
        .toSortedMap()
        .entries
        .toList()
        .takeLast(5)
    Column(Modifier.fillMaxWidth()) {
        if (byDate.isEmpty()) {
            EmptyState(
                "No attendance recorded",
                "Take attendance for a section and the weekly average appears here.",
                actionLabel = null,
            )
        } else {
            val values = byDate.map { (_, marks) ->
                val counted = marks.count { it.status != "unmarked" }
                if (counted == 0) null else (marks.count { it.status == "present" || it.status == "late" } * 100) / counted
            }
            val average = values.filterNotNull().let { if (it.isEmpty()) 0 else it.sum() / it.size }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
            ) {
                Text("Attendance this week", style = SntchType.RowTitle)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (average > 0) {
                        val days = values.count { it != null }
                        "Average $average% · $days ${if (days == 1) "day" else "days"} recorded"
                    } else {
                        "Waiting for saved attendance."
                    },
                    style = SntchType.Secondary,
                )
                Spacer(Modifier.height(4.dp))
                WeeklyBars(
                    values = values,
                    labels = byDate.map { (date, _) -> weekdayShort(date) },
                    scaleLabel = "0–100% present",
                )
            }
        }
    }
}

@Composable
fun AttendanceScreen(vm: TeacherVm, onBack: () -> Unit) {
    val students by vm.students.collectAsState(initial = emptyList())
    val attendance by vm.attendance.collectAsState(initial = emptyList())
    val link by vm.link.collectAsState()
    val sections = sectionsOf(students)
    val section = vm.section

    LaunchedEffect(sections) {
        if (section.isBlank() && sections.isNotEmpty()) vm.selectSection(sections.first())
    }
    val scopedRows = attendance.filter { it.section == section && it.date == todayIso() }
    LaunchedEffect(scopedRows, section) { vm.seedAttendance(scopedRows) }

    val roster = students.filter { it.section == section }
    val draft = vm.attendanceDraft
    val done = roster.count { draft[it.id]?.let { status -> status != "unmarked" } == true }
    val pending = scopedRows.any { it.pendingSync }

    ScreenColumn {
        com.sntch.app.design.TopBar("Attendance", onBack)
        Spacer(Modifier.height(6.dp))
        Text(
            "${section.ifBlank { "Your" }} section, ${prettyDateToday()}",
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(12.dp))
        if (sections.size > 1) {
            SectionTabs(
                sections.map { it },
                selected = sections.indexOf(section).coerceAtLeast(0),
                onSelect = { vm.selectSection(sections[it]) },
            )
        }
        if (link.state != com.sntch.app.data.LinkState.Connected) {
            Notice("Working offline. Marks are saved on this device and sync when the controller returns.")
            Spacer(Modifier.height(10.dp))
        }
        if (pending) {
            StatusText("Attendance for today is pending controller confirmation.", Tone.Warn)
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("$done of ${roster.size} marked", style = SntchType.Secondary)
            Text(
                if (roster.isNotEmpty() && done == roster.size) "Complete" else "In progress",
                style = SntchType.Secondary.copy(fontWeight = FontWeight.SemiBold),
            )
        }
        Spacer(Modifier.height(6.dp))
        ProgressLine(if (roster.isEmpty()) 0f else done.toFloat() / roster.size)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallButton("Mark all present", onClick = { vm.markAllPresent(roster) }, enabled = roster.isNotEmpty())
            SmallButton("Undo", onClick = { vm.undo() }, enabled = vm.canUndo)
        }
        Spacer(Modifier.height(8.dp))
        if (roster.isEmpty()) {
            EmptyState(
                "No students in this section",
                "Import your roster or add a student before taking attendance.",
            )
        }
        roster.forEach { student ->
            AttendanceRow(student, draft[student.id]) { status -> vm.mark(student.id, status) }
        }
        Text(
            "P present, A absent, L late. Tap the selected mark to clear it.",
            style = SntchType.Secondary.copy(fontSize = 11.sp),
            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
        )
        ErrorText(vm.error)
        PrimaryButton(
            text = if (pending) "Save changes" else "Save attendance",
            onClick = { vm.saveAttendance(todayIso()) {} },
            enabled = roster.isNotEmpty() && done > 0,
            loading = vm.busy,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Saving sends each marked student to the controller. Unconfirmed marks stay visible as pending sync.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }
}

@Composable
private fun AttendanceRow(student: StudentEntity, status: String?, onPick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(student.name, style = SntchType.RowTitle)
            val cleared = status == null || status == "unmarked"
            Text(
                if (cleared) "Not marked" else status.replaceFirstChar { it.uppercase() },
                style = SntchType.Secondary.copy(
                    color = if (cleared) Sn.WarnText else Sn.Muted,
                    fontSize = 12.sp,
                ),
            )
        }
        Spacer(Modifier.width(8.dp))
        AttendancePicker(status, onPick)
    }
    Hairline()
}
