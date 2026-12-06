package com.sntch.app.ui.teacher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import com.sntch.app.data.validSchoolEmail
import com.sntch.app.data.validStudentNumber
import com.sntch.app.data.normalizeSchoolEmail
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.data.StudentEntity
import com.sntch.app.data.HardwareV2Repository
import com.sntch.app.data.V2ClassroomState
import com.sntch.app.design.CardSurface
import com.sntch.app.design.EmptyState
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Hairline
import com.sntch.app.design.Hero
import com.sntch.app.design.KeyValueRow
import com.sntch.app.design.Notice
import com.sntch.app.design.PersonRow
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SectionLabel
import com.sntch.app.design.SectionTabs
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.Space
import com.sntch.app.design.Stat
import com.sntch.app.design.StatStrip
import com.sntch.app.design.StatusWord
import com.sntch.app.design.TopBar
import com.sntch.app.design.initialsOf
import com.sntch.app.ui.statusLabel
import com.sntch.app.ui.statusTone
import com.sntch.app.ui.CsvImport
import com.sntch.app.ui.TeacherVm
import com.sntch.app.ui.attendancePercent
import com.sntch.app.ui.parseRosterCsv
import com.sntch.app.ui.rosterCsv
import com.sntch.app.ui.sectionsOf
import com.sntch.app.ui.shareCsv
import com.sntch.app.ui.todayIso
import com.sntch.app.ui.QrCode
import kotlinx.coroutines.launch

@Composable
fun ClassroomScreen(
    vm: TeacherVm,
    onStudent: (Int) -> Unit,
    onImport: () -> Unit,
    onAdd: () -> Unit,
) {
    val students by vm.students.collectAsState(initial = emptyList())
    val sections = sectionsOf(students)
    val context = LocalContext.current
    LaunchedEffect(sections) {
        if (vm.section.isBlank() && sections.isNotEmpty()) vm.selectSection(sections.first())
    }
    val scoped = students
        .filter { vm.section.isBlank() || it.section == vm.section }
        .filter { vm.search.isBlank() || it.name.contains(vm.search, ignoreCase = true) || it.number.contains(vm.search) }

    ScreenColumn {
        ScreenHeading("Classroom roster", "Manage students by section.")
        Spacer(Modifier.height(16.dp))
        if (sections.size > 1) {
            SectionTabs(
                sections,
                selected = sections.indexOf(vm.section).coerceAtLeast(0),
                onSelect = { vm.selectSection(sections[it]) },
            )
        }
        SntchField(
            label = null,
            value = vm.search,
            onValueChange = { vm.search = it },
            placeholder = "Search students",
            keyboardType = KeyboardType.Text,
            softBorder = true,
        )
        if (students.isEmpty()) {
            EmptyState(
                "No students yet",
                "Import your roster as number, name, section, or add one student at a time.",
                actionLabel = "Import roster",
                onAction = onImport,
            )
        } else if (scoped.isEmpty()) {
            EmptyState(
                "No matching students",
                if (vm.search.isNotBlank()) "No student in this section matches \"${vm.search}\"." else "This section has no students yet.",
            )
        } else {
            TeacherReferenceList {
                scoped.forEachIndexed { index, student ->
                    TeacherReferenceRow(
                        title = student.name,
                        subtitle = if (student.email.isBlank()) student.number else "${student.number} · ${student.email}",
                        divider = index > 0,
                        onClick = { onStudent(student.id) },
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GhostButton("Import roster", onClick = onImport, modifier = Modifier.weight(1f))
            GhostButton("Add student", onClick = onAdd, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        GhostButton(
            "Export CSV",
            onClick = {
                val fileName = "sntch-roster-${(vm.section.ifBlank { "all" }).lowercase()}.csv"
                shareCsv(context, fileName, rosterCsv(students.filter { vm.section.isBlank() || it.section == vm.section }))
            },
            enabled = students.isNotEmpty(),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "The roster lives on the controller. Imported rows stay listed as pending sync until the controller confirms them.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }
}

@Composable
fun TeacherClassroomDetailsScreen(
    repo: HardwareV2Repository,
    localProfileId: String,
    classroomId: String,
    onBack: () -> Unit,
    onManageRoster: () -> Unit,
    onHardware: () -> Unit,
) {
    var state by remember { mutableStateOf<V2ClassroomState?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showQr by remember { mutableStateOf(false) }
    var refreshId by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(repo, classroomId, refreshId) {
        loading = true
        error = null
        try {
            repo.openClassroom(classroomId)
            state = repo.classroomState()
        } catch (failure: Exception) {
            error = failure.message ?: "Classroom details could not be loaded."
        } finally {
            loading = false
        }
    }

    fun perform(action: suspend () -> V2ClassroomState) {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try {
                state = action()
            } catch (failure: Exception) {
                error = failure.message ?: "The controller could not update this classroom."
            } finally {
                busy = false
            }
        }
    }

    val current = state
    val classroom = current?.classrooms?.firstOrNull { it.id == classroomId }
    val hardwareId = repo.hardwareId()
    val qrPayload = current?.activeCode?.takeIf {
        hardwareId.matches(Regex("[A-Za-z0-9_-]{1,32}")) &&
            it.matches(Regex("SNT-[0-9A-F]{8}"))
    }?.let { "sntch://class/v2/$hardwareId/$it" }

    ScreenColumn {
        TopBar("Classrooms", onBack)
        if (loading && current == null) {
            Notice("Loading classroom details from the controller…")
        } else if (current == null || classroom == null) {
            EmptyState(
                "Classroom unavailable",
                error ?: "The selected classroom is no longer available on this controller.",
                actionLabel = if (current == null) "Connect hardware" else null,
                onAction = if (current == null) onHardware else null,
            )
            if (current == null) GhostButton("Retry", onClick = { refreshId++ }, enabled = !busy)
        } else {
            ScreenHeading(classroom.name)
            PrimaryButton(
                if (showQr) "Hide SESSION QR" else "Show SESSION QR",
                onClick = { showQr = !showQr },
                enabled = qrPayload != null,
            )
            if (showQr && qrPayload != null) {
                CardSurface {
                    QrCode(qrPayload, 184.dp)
                    Text("Scan to join ${classroom.name}.", style = SntchType.Secondary)
                }
            }
            CardSurface {
                KeyValueRow(
                    "Session code",
                    "${current.activeCode}\nShare this code or the SESSION QR. It is not a password.",
                )
                KeyValueRow(
                    "Session",
                    if (current.enrollmentOpen) "Open. Students can join with the SESSION QR or code."
                    else "Closed. Students cannot request to join right now.",
                )
                GhostButton(
                    if (current.enrollmentOpen) "Close session" else "Open session",
                    onClick = {
                        perform { repo.setEnrollment(!current.enrollmentOpen, null) }
                    },
                    enabled = !busy,
                )
                KeyValueRow(
                    "Approval",
                    if (current.autoApprove) {
                        "Eligible students join automatically. Changed devices still need your review."
                    } else {
                        "You approve every request."
                    },
                    showDivider = false,
                )
                GhostButton(
                    if (current.autoApprove) "Manual approval" else "Automatic approval",
                    onClick = { perform { repo.setEnrollment(null, !current.autoApprove) } },
                    enabled = !busy,
                )
            }
            error?.let { ErrorText(it) }
            SectionLabel("Waiting for approval")
            if (current.reviews.isEmpty()) {
                EmptyState("No requests", "New students who ask to join appear here.")
            } else {
                TeacherReferenceList {
                    current.reviews.forEachIndexed { index, request ->
                        Column(Modifier.fillMaxWidth()) {
                            TeacherReferenceRow(
                                title = request.studentNumber.ifBlank { "Student request" },
                                subtitle = request.reason.ifBlank { "Wants to join" },
                                divider = index > 0,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                PrimaryButton(
                                    "Approve",
                                    onClick = {
                                        perform {
                                            repo.review(localProfileId, request.installationId, true)
                                            repo.classroomState()
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                )
                                GhostButton(
                                    "Deny",
                                    onClick = {
                                        perform {
                                            repo.review(localProfileId, request.installationId, false)
                                            repo.classroomState()
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
            SectionLabel("Students (${current.members.count { !it.revoked }})")
            val members = current.members.filterNot { it.revoked }
            if (members.isEmpty()) {
                EmptyState("No students yet", "Students appear here after they join with the session code.")
            } else {
                TeacherReferenceList {
                    members.forEachIndexed { index, member ->
                        Column(Modifier.fillMaxWidth()) {
                            TeacherReferenceRow(
                                title = member.studentNumber.ifBlank { "Student" },
                                subtitle = "Approved",
                                divider = index > 0,
                            )
                            GhostButton(
                                "Remove",
                                onClick = {
                                    perform {
                                        repo.revoke(member.profileId)
                                        repo.classroomState()
                                    }
                                },
                                enabled = !busy,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            GhostButton("Manage student roster", onClick = onManageRoster)
            GhostButton("Refresh", onClick = { refreshId++ }, enabled = !busy)
        }
    }
}

@Composable
fun StudentProfileScreen(vm: TeacherVm, studentId: Int, onBack: () -> Unit) {
    val students by vm.students.collectAsState(initial = emptyList())
    val attendance by vm.attendance.collectAsState(initial = emptyList())
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val student = students.firstOrNull { it.id == studentId }
    ScreenColumn {
        TopBar("Student profile", onBack)
        if (student == null) {
            EmptyState("Student not found", "The controller no longer lists this student. Refresh the roster.")
            return@ScreenColumn
        }
        Hero(student.name, "${student.number}, ${student.section} section")
        CardSurface {
            KeyValueRow("School email", student.email.ifBlank { "Not on file" }, showDivider = false)
        }
        val records = attendance.filter { it.studentId == student.id }
        val studentSubs = submissions.filter { it.studentId == student.id || it.studentName.equals(student.name, true) }
        val scored = studentSubs.filter { it.total > 0 }
        val average = if (scored.isEmpty()) null else scored.sumOf { it.percent } / scored.size
        StatStrip(
            listOf(
                Stat(if (records.isEmpty()) "—" else "${attendancePercent(records)}%", "Attendance"),
                Stat(average?.let { "$it%" } ?: "—", "Average score"),
            ),
        )
        SectionLabel("Recent records")
        if (studentSubs.isEmpty()) {
            EmptyState("No submissions", "Scores appear after the controller receives this student's work.")
        } else {
            studentSubs.take(8).forEach { submission ->
                PersonRow(
                    title = submission.title,
                    secondary = if (submission.total > 0) {
                        "${submission.score} of ${submission.total} points"
                    } else if (submission.pendingSync) {
                        "Waiting for controller confirmation"
                    } else {
                        statusLabel(submission.status)
                    },
                    trailing = {
                        StatusWord(
                            if (submission.pendingSync) "Pending sync" else statusLabel(submission.status),
                            if (submission.pendingSync) com.sntch.app.design.Tone.Warn else statusTone(submission.status),
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionLabel("Not on this firmware")
        CardSurface {
            KeyValueRow(
                "Edit student",
                "Import the same student number to update the name, section, or school email.",
            )
            KeyValueRow("Archive student", "No endpoint. Students cannot be archived or removed by this firmware.", showDivider = false)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Student records are owned by the controller. This screen shows the cached snapshot.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }
}

@Composable
fun ImportRosterScreen(vm: TeacherVm, onBack: () -> Unit) {
    val students by vm.students.collectAsState(initial = emptyList())
    var text by remember { mutableStateOf("") }
    val import = remember(text, vm.section, students) {
        parseRosterCsv(text, vm.section, students.map { it.number }.toSet(), requireEmail = true)
    }

    ScreenColumn {
        TopBar("Import roster", onBack)
        Spacer(Modifier.height(6.dp))
        Text("Paste CSV rows", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text(
            "One student per line: number, name, section, school email. Leave the section column blank to use ${vm.section.ifBlank { "the selected section" }}. Use the exact existing number to update a student.",
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(12.dp))
        SntchField(
            label = "CSV",
            value = text,
            onValueChange = { text = it },
            placeholder = "number,name,section,email",
            singleLine = false,
            minLines = 7,
        )
        if (text.isNotBlank()) {
            PreviewBlock(import, students.size)
            Spacer(Modifier.height(12.dp))
        }
        ErrorText(vm.error)
        PrimaryButton(
            "Confirm import",
            onClick = { vm.addStudents(import.entries) { onBack() } },
            enabled = import.ok && !vm.busy,
            loading = vm.busy,
        )
        Spacer(Modifier.height(10.dp))
        Notice("Valid rows are queued for the controller. Repeated numbers within this CSV are skipped.")
    }
}

@Composable
private fun PreviewBlock(import: CsvImport, existing: Int) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
    ) {
        Text(
            "${import.entries.size} roster row${if (import.entries.size == 1) "" else "s"} ready",
            style = SntchType.RowTitle,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Roster currently has $existing student${if (existing == 1) "" else "s"} on this device.",
            style = SntchType.Secondary,
        )
        if (import.duplicates.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("Skipped duplicate numbers: ${import.duplicates.joinToString(", ")}", style = SntchType.Secondary.copy(color = Sn.WarnText))
        }
        if (import.errors.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            import.errors.take(4).forEach { error ->
                Text(error, style = SntchType.Secondary.copy(color = Sn.Danger))
            }
        }
    }
}

@Composable
fun AddStudentScreen(vm: TeacherVm, onBack: () -> Unit) {
    var number by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var section by remember { mutableStateOf(vm.section) }
    var localError by remember { mutableStateOf<String?>(null) }

    ScreenColumn {
        TopBar("Add student", onBack)
        Spacer(Modifier.height(6.dp))
        Text("Add to roster", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text("The controller confirms the new student on the next sync.", style = SntchType.Subtitle)
        Spacer(Modifier.height(12.dp))
        SntchField("Full name", name, { name = it }, placeholder = "Ana Reyes")
        SntchField("Student number", number, { number = it }, placeholder = "20240101", keyboardType = KeyboardType.Number)
        SntchField("School email (required)", email, { email = it }, placeholder = "name@school.edu", keyboardType = KeyboardType.Email)
        SntchField("Section", section, { section = it }, placeholder = "Narra")
        ErrorText(localError ?: vm.error)
        PrimaryButton(
            "Add student",
            onClick = {
                localError = when {
                    !validStudentNumber(number) -> "Enter the student number using digits only."
                    name.isBlank() -> "Enter the student's full name."
                    !validSchoolEmail(email) -> "Enter the student's valid school email."
                    section.isBlank() -> "Enter the section."
                    else -> null
                }
                if (localError == null) {
                    vm.addStudents(
                        listOf(com.sntch.app.data.RosterEntry(number.trim(), name.trim(), section.trim(), normalizeSchoolEmail(email))),
                    ) { onBack() }
                }
            },
            enabled = !vm.busy,
            loading = vm.busy,
        )
        Spacer(Modifier.height(10.dp))
        Notice("The student is cached now and marked pending sync until the controller accepts the roster change.")
    }
}
