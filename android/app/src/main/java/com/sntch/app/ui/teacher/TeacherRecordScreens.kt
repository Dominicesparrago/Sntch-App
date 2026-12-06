package com.sntch.app.ui.teacher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.data.StudentEntity
import com.sntch.app.design.CardSurface
import com.sntch.app.design.ConfirmSheet
import com.sntch.app.design.ConnectionCard
import com.sntch.app.design.EmptyState
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Hero
import com.sntch.app.design.KeyValueRow
import com.sntch.app.design.Notice
import com.sntch.app.design.PersonRow
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SectionLabel
import com.sntch.app.design.SectionTabs
import com.sntch.app.design.SegmentedControl
import com.sntch.app.design.SntchSheet
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.Stat
import com.sntch.app.design.StatStrip
import com.sntch.app.design.StatusWord
import com.sntch.app.design.Tone
import com.sntch.app.design.TopBar
import com.sntch.app.design.initialsOf
import com.sntch.app.ui.TeacherVm
import com.sntch.app.ui.attendancePercent
import com.sntch.app.ui.clockOf
import com.sntch.app.ui.csvEscape
import com.sntch.app.ui.durationText
import com.sntch.app.ui.eventWallClock
import com.sntch.app.ui.formatBytes
import com.sntch.app.ui.linkUi
import com.sntch.app.ui.printReport
import com.sntch.app.ui.relativeTime
import com.sntch.app.ui.sectionsOf
import com.sntch.app.ui.shareCsv
import com.sntch.app.ui.teacherDisplayName

@Composable
fun RecordsScreen(vm: TeacherVm) {
    val students by vm.students.collectAsState(initial = emptyList())
    val attendance by vm.attendance.collectAsState(initial = emptyList())
    val submissions by vm.submissions.collectAsState(initial = emptyList())
    val items by vm.items.collectAsState(initial = emptyList())
    val sections = sectionsOf(students)
    val context = LocalContext.current
    LaunchedEffect(sections) {
        if (vm.section.isBlank() && sections.isNotEmpty()) vm.selectSection(sections.first())
    }
    val roster = students.filter { vm.section.isBlank() || it.section == vm.section }
    val ids = roster.map { it.id }.toSet()
    val scopedSubs = submissions.filter { it.studentId in ids }
    val scored = scopedSubs.filter { it.total > 0 }
    val average = if (scored.isEmpty()) null else scored.sumOf { it.percent } / scored.size
    val withSubmission = roster.count { student -> scopedSubs.any { it.studentId == student.id } }
    val completion = if (roster.isEmpty()) 0 else (withSubmission * 100) / roster.size
    val published = items.count { it.remoteId > 0 && it.status == "active" }

    ScreenColumn {
        ScreenHeading("Records", "Class performance and student records")
        Spacer(Modifier.height(16.dp))
        if (sections.size > 1) {
            SectionTabs(
                sections,
                selected = sections.indexOf(vm.section).coerceAtLeast(0),
                onSelect = { vm.selectSection(sections[it]) },
            )
        }
        StatStrip(
            listOf(
                Stat(average?.let { "$it%" } ?: "—", "Class average"),
                Stat(if (roster.isEmpty()) "—" else "$completion%", "Completion"),
            ),
        )
        SectionLabel("Students")
        if (roster.isEmpty()) {
            EmptyState("No students in this section", "Import a roster to see records.")
        } else {
            roster.forEach { student ->
                val pct = attendancePercent(attendance.filter { it.studentId == student.id })
                PersonRow(
                    title = student.name,
                    secondary = if (attendance.any { it.studentId == student.id }) "Attendance $pct%" else "No attendance recorded",
                    initials = initialsOf(student.name),
                    trailing = {
                        StatusWord(
                            if (pct >= 90) "On track" else "Follow up",
                            if (pct >= 90) Tone.Forest else Tone.Warn,
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GhostButton(
                "Export CSV",
                onClick = {
                    shareCsv(
                        context,
                        "sntch-records-${(vm.section.ifBlank { "all" }).lowercase()}.csv",
                        recordsCsv(vm.section, roster, attendance, scopedSubs, average, completion),
                    )
                },
                enabled = roster.isNotEmpty(),
                modifier = Modifier.weight(1f),
            )
            GhostButton(
                "Print report",
                onClick = {
                    printReport(
                        context,
                        "SNTCH records ${vm.section}",
                        recordsLines(vm.section, roster, attendance, scopedSubs, average, completion),
                    )
                },
                enabled = roster.isNotEmpty(),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Averages use only scores the controller has returned. $published published item${if (published == 1) "" else "s"} available for this class.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }
}

private fun recordsCsv(
    section: String,
    roster: List<StudentEntity>,
    attendance: List<com.sntch.app.data.AttendanceEntity>,
    submissions: List<com.sntch.app.data.SubmissionEntity>,
    average: Int?,
    completion: Int,
): String = buildString {
    appendLine("number,name,section,attendance_percent,submissions,average_percent")
    roster.sortedBy { it.name }.forEach { student ->
        val studentSubs = submissions.filter { it.studentId == student.id }
        val scored = studentSubs.filter { it.total > 0 }
        val avg = if (scored.isEmpty()) "" else (scored.sumOf { it.percent } / scored.size).toString()
        appendLine(
            listOf(
                student.number,
                student.name,
                student.section,
                attendancePercent(attendance.filter { it.studentId == student.id }).toString(),
                studentSubs.size.toString(),
                avg,
            ).joinToString(",") { csvEscape(it) },
        )
    }
    appendLine()
    appendLine("class_section,${csvEscape(section)}")
    appendLine("class_average,${average?.toString() ?: "not available"}")
    appendLine("completion_percent,$completion")
}

private fun recordsLines(
    section: String,
    roster: List<StudentEntity>,
    attendance: List<com.sntch.app.data.AttendanceEntity>,
    submissions: List<com.sntch.app.data.SubmissionEntity>,
    average: Int?,
    completion: Int,
): List<String> = buildList {
    add("Section: ${section.ifBlank { "All sections" }}")
    add("Class average: ${average?.let { "$it%" } ?: "not available"}")
    add("Completion: $completion%")
    add("")
    add("Student number   Name                 Attendance   Submissions")
    roster.sortedBy { it.name }.forEach { student ->
        val pct = attendancePercent(attendance.filter { it.studentId == student.id })
        val count = submissions.count { it.studentId == student.id }
        add("${student.number.padEnd(17)}${student.name.take(21).padEnd(22)}$pct%         $count")
    }
}

@Composable
fun DeviceScreen(
    vm: TeacherVm,
    controllerUrl: String,
    onBack: () -> Unit,
    onUnpaired: () -> Unit,
    onHardwareV2: (() -> Unit)? = null,
) {
    val device by vm.device.collectAsState(initial = null)
    val events by vm.events.collectAsState(initial = emptyList())
    val link by vm.link.collectAsState()
    val linkStage by vm.linkStage.collectAsState()
    var confirmUnpair by remember { mutableStateOf(false) }

    ScreenColumn {
        TopBar("Device", onBack)
        Spacer(Modifier.height(6.dp))
        Text("SNTCH controller", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        if (onHardwareV2 != null) {
            PrimaryButton("Connect SNTCH device", onClick = onHardwareV2)
            Spacer(Modifier.height(12.dp))
        }
        Text(controllerUrl, style = SntchType.Subtitle)
        Spacer(Modifier.height(12.dp))
        ConnectionCard(linkUi(link, controllerUrl, linkStage, retrying = vm.retryingLink), onRetry = vm::retryLink)
        Spacer(Modifier.height(12.dp))
        if (device == null) {
            EmptyState(
                "No controller snapshot",
                "The controller has not returned device status yet. Connect to its Wi-Fi and retry.",
            )
        } else {
            CardSurface {
                KeyValueRow("Controller status", if (link.state == com.sntch.app.data.LinkState.Connected) "Running" else "Unreachable")
                KeyValueRow("Device name", device?.name.orEmpty().ifBlank { "Not reported" })
                KeyValueRow("Firmware", device?.firmware.orEmpty().ifBlank { "Not reported" })
                KeyValueRow("IP address", device?.ip.orEmpty().ifBlank { "Not reported" })
                KeyValueRow("Wi-Fi", device?.ssid.orEmpty().ifBlank { "Not reported" })
                KeyValueRow("Uptime", durationText(device?.uptimeMs ?: 0))
                KeyValueRow("Registered students", (device?.students ?: 0).toString())
                KeyValueRow("Open sessions", (device?.openSessions ?: 0).toString())
                KeyValueRow("Latency", "${device?.latencyMs ?: 0} ms")
                KeyValueRow("Free heap", formatBytes(device?.freeHeap ?: 0))
                KeyValueRow(
                    "Storage",
                    if ((device?.storageTotal ?: 0) > 0) {
                        "${formatBytes(device?.storageUsed ?: 0)} of ${formatBytes(device?.storageTotal ?: 0)} used"
                    } else {
                        "Unknown"
                    },
                )
                KeyValueRow(
                    "Last sync",
                    (device?.lastSyncMs ?: 0).takeIf { it > 0 }?.let { relativeTime(it) } ?: "Not yet",
                    showDivider = false,
                )
            }
            if (device?.storageError == true) {
                Spacer(Modifier.height(10.dp))
                Notice("The controller reports a storage problem. Submissions and records may not be saved.")
                Spacer(Modifier.height(10.dp))
            }
        }
        // The hardware event log stays a controller interface; it is separate
        // from the academic notification centre.
        SectionLabel("Controller activity")
        if (events.isEmpty()) {
            EmptyState(
                "No controller activity",
                "Submissions, joins and attendance appear after the controller reports them.",
            )
        } else {
            TeacherReferenceList {
                events.take(12).forEachIndexed { index, event ->
                    val at = eventWallClock(event, device)
                    TeacherReferenceRow(
                        event.text,
                        at?.let { "${clockOf(it)} · ${relativeTime(it)}" } ?: "Recorded by the controller",
                        divider = index > 0,
                    )
                }
            }
        }

        SectionLabel("Not on this firmware")
        CardSurface {
            KeyValueRow("Restart controller", "No endpoint. Restart it physically or from the school IT console.")
            KeyValueRow("Back up now", "No endpoint. Records stay on the controller; export CSV from Records.")
            KeyValueRow("microSD volume", "Not exposed to the app.", showDivider = false)
        }
        Spacer(Modifier.height(12.dp))
        Notice("This firmware does not expose restart, backup or microSD APIs, so the app does not offer buttons that could not work.")
        Spacer(Modifier.height(12.dp))
        GhostButton("Unpair this device", onClick = { confirmUnpair = true })
    }

    ConfirmSheet(
        visible = confirmUnpair,
        title = "Unpair this device",
        message = "The controller address, cached roster and both sign-in tokens are removed from this phone. Controller data is not deleted.",
        confirmLabel = "Unpair",
        destructive = true,
        onConfirm = {
            confirmUnpair = false
            vm.unpair(onUnpaired)
        },
        onDismiss = { confirmUnpair = false },
    )
}

@Composable
fun TeacherAccountScreen(
    vm: TeacherVm,
    controllerUrl: String,
    onBack: () -> Unit,
    onDevice: () -> Unit,
    onSignedOut: () -> Unit,
    onAiAssistant: (() -> Unit)? = null,
    onEditLocalProfile: (() -> Unit)? = null,
) {
    val students by vm.students.collectAsState(initial = emptyList())
    val link by vm.link.collectAsState()
    val linkStage by vm.linkStage.collectAsState()
    var gap by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var showCorrect by remember { mutableStateOf(vm.prefs.showCorrect) }
    val sections = sectionsOf(students)

    ScreenColumn {
        TopBar("Profile", onBack)
        ScreenHeading(teacherDisplayName(vm.email), "Teacher profile")
        Spacer(Modifier.height(16.dp))
        TeacherReferenceList {
            TeacherReferenceRow("School email", vm.email.ifBlank { "Not set" })
            TeacherReferenceRow("Sections", sections.joinToString(", ").ifBlank { "Not loaded" }, divider = true)
            TeacherReferenceRow("Sign-in", "Controller passcode", divider = true)
        }
        SectionLabel("Classroom controller")
        ConnectionCard(linkUi(link, controllerUrl, linkStage, retrying = vm.retryingLink), onRetry = vm::retryLink)
        SectionLabel("Student answer review")
        SegmentedControl(
            listOf("Visible after review", "Hidden"),
            if (showCorrect) 0 else 1,
            {
                showCorrect = it == 0
                vm.setShowCorrect(it == 0)
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Controls whether students can open the answer key on their results.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
        Spacer(Modifier.height(16.dp))
        if (onAiAssistant != null) {
            GhostButton("AI internet access", onClick = onAiAssistant)
            Spacer(Modifier.height(10.dp))
        }
        GhostButton("Device and controller", onClick = onDevice)
        Spacer(Modifier.height(10.dp))
        GhostButton(
            if (onEditLocalProfile != null) "Edit local profile" else "Edit profile",
            onClick = { if (onEditLocalProfile != null) onEditLocalProfile() else gap = true },
        )
        Spacer(Modifier.height(10.dp))
        GhostButton("Sign out", onClick = { confirmSignOut = true })
        Spacer(Modifier.height(12.dp))
        Notice(
            "This controller firmware has no teacher accounts. The passcode is the only credential the controller checks; the name and email above are kept on this device only.",
        )
    }

    SntchSheet(gap, { gap = false }) {
        Text("Edit profile", style = SntchType.SheetTitle)
        Spacer(Modifier.height(6.dp))
        Text(
            "This controller has no teacher-account endpoint. School-directory details are managed by school IT; local profile details can be edited on this device.",
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(18.dp))
        PrimaryButton("Close", onClick = { gap = false })
    }

    ConfirmSheet(
        visible = confirmSignOut,
        title = "Sign out",
        message = "Attendance and records stay saved on the controller. Pending changes on this device stay queued.",
        confirmLabel = "Sign out",
        onConfirm = {
            confirmSignOut = false
            vm.signOut()
            onSignedOut()
        },
        onDismiss = { confirmSignOut = false },
    )
}
