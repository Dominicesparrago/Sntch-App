package com.sntch.app.ui

import com.sntch.app.data.DeviceEntity
import com.sntch.app.data.EventEntity
import com.sntch.app.design.Tone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val prettyFormatter = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)
private val shortTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

fun todayIso(): String = LocalDate.now().toString()

fun prettyDate(iso: String): String = try {
    LocalDate.parse(iso).format(prettyFormatter)
} catch (error: Exception) {
    iso
}

fun prettyDateToday(): String = LocalDate.now().format(prettyFormatter)

fun greeting(): String {
    val hour = java.time.LocalTime.now().hour
    return when {
        hour < 12 -> "Good morning"
        hour < 18 -> "Good afternoon"
        else -> "Good evening"
    }
}

fun timeOfDay(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(shortTimeFormatter)

/**
 * Controller events carry uptime, not wall-clock time. The snapshot's device
 * uptime anchors them to the phone clock, accurate to one poll interval.
 */
fun eventWallClock(event: EventEntity, device: DeviceEntity?, nowMs: Long = System.currentTimeMillis()): Long? {
    if (device == null || device.uptimeMs <= 0) return null
    val ageMs = (device.uptimeMs - event.atMs).coerceAtLeast(0)
    return nowMs - ageMs
}

fun relativeTime(epochMs: Long): String {
    val age = (System.currentTimeMillis() - epochMs).coerceAtLeast(0)
    val minutes = age / 60_000
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} d ago"
    }
}

/** Countdown text for exam timers: mm:ss (or h:mm:ss past an hour). */
fun countdownText(seconds: Int): String {
    val total = seconds.coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

fun durationText(ms: Long): String {
    if (ms <= 0) return "0 minutes"
    val totalMinutes = ms / 60_000
    val days = totalMinutes / (24 * 60)
    val hours = (totalMinutes % (24 * 60)) / 60
    val minutes = totalMinutes % 60
    return when {
        days > 0 -> "$days d, $hours h"
        hours > 0 -> "$hours h, $minutes min"
        else -> "$minutes min"
    }
}

fun percentOf(part: Int, whole: Int): Int =
    if (whole <= 0) 0 else ((part.toFloat() / whole) * 100).toInt()

fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 KB"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
}

fun statusTone(status: String): Tone = when (status.lowercase()) {
    "live", "active", "published", "graded", "reviewed", "present", "available", "connected", "ok" -> Tone.Forest
    "paused", "draft", "pending", "pending review", "late", "follow up", "warn", "warning" -> Tone.Warn
    "ended", "archived", "absent", "overdue", "failed", "timeout", "not submitted", "error" -> Tone.Danger
    else -> Tone.Forest
}

fun statusLabel(status: String): String = when (status.lowercase()) {
    "active" -> "Published"
    "completed" -> "Archived"
    "draft" -> "Draft"
    // The controller uses "pending" for a submitted activity that still has to
    // be reviewed. Unsynced local writes are shown through the pending-sync
    // flag instead, never through this label.
    "pending" -> "Awaiting review"
    "graded" -> "Graded"
    "reviewed" -> "Reviewed"
    "live" -> "Live"
    "paused" -> "Paused"
    "ended" -> "Ended"
    "ready" -> "Ready"
    else -> status.replaceFirstChar { it.uppercase() }
}

fun wordCount(text: String): Int =
    text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

fun attendancePercent(records: List<com.sntch.app.data.AttendanceEntity>): Int {
    val counted = records.filter { it.status != "unmarked" }
    if (counted.isEmpty()) return 0
    val present = counted.count { it.status == "present" || it.status == "late" }
    return percentOf(present, counted.size)
}

fun csvEscape(value: String): String =
    if (value.contains(',') || value.contains('"') || value.contains('\n')) {
        "\"" + value.replace("\"", "\"\"") + "\""
    } else value

// ---------------------------------------------------------------------------
// Roster import
// ---------------------------------------------------------------------------

data class CsvImport(
    val entries: List<com.sntch.app.data.RosterEntry>,
    val duplicates: List<String>,
    val errors: List<String>,
) {
    val ok: Boolean get() = entries.isNotEmpty()
}

/**
 * Parses `number,name,section` CSV with an optional header. A two-column row
 * inherits the selected section. Duplicates are skipped and reported, never
 * silently merged or overwritten.
 */
fun parseRosterCsv(
    text: String,
    defaultSection: String,
    existingNumbers: Set<String> = emptySet(),
    requireEmail: Boolean = false,
): CsvImport {
    val entries = mutableListOf<com.sntch.app.data.RosterEntry>()
    val duplicates = mutableListOf<String>()
    val errors = mutableListOf<String>()
    val seen = if (requireEmail) mutableSetOf() else existingNumbers.map { it.trim().lowercase() }.toMutableSet()

    text.lineSequence().forEachIndexed { index, raw ->
        val line = raw.trim()
        if (line.isEmpty()) return@forEachIndexed
        if (index == 0 && line.lowercase().startsWith("number")) return@forEachIndexed
        val cells = splitCsvLine(line).map { it.trim() }
        if (cells.isEmpty()) return@forEachIndexed
        val number = cells.getOrNull(0).orEmpty()
        val name = cells.getOrNull(1).orEmpty()
        val section = cells.getOrNull(2).orEmpty().ifBlank { defaultSection }
        val email = cells.getOrNull(3).orEmpty()
        val key = if (requireEmail) number else number.lowercase()
        when {
            number.isBlank() || name.isBlank() ->
                errors += "Line ${index + 1}: student number and full name are required."
            seen.contains(key) ->
                duplicates += number
            requireEmail && (number.length > 20 || (number !in existingNumbers && !com.sntch.app.data.validStudentNumber(number))) ->
                errors += "Line ${index + 1}: new student numbers must use 1–20 digits."
            requireEmail && !com.sntch.app.data.validSchoolEmail(email) ->
                errors += "Line ${index + 1}: a valid school email is required."
            else -> {
                seen += key
                entries += com.sntch.app.data.RosterEntry(number = number, name = name, section = section,
                    email = com.sntch.app.data.normalizeSchoolEmail(email))
            }
        }
    }
    return CsvImport(entries, duplicates, errors)
}

private fun splitCsvLine(line: String): List<String> {
    val cells = mutableListOf<String>()
    val current = StringBuilder()
    var quoted = false
    var index = 0
    while (index < line.length) {
        val char = line[index]
        when {
            char == '"' && quoted && index + 1 < line.length && line[index + 1] == '"' -> {
                current.append('"')
                index++
            }
            char == '"' -> quoted = !quoted
            char == ',' && !quoted -> {
                cells += current.toString()
                current.clear()
            }
            else -> current.append(char)
        }
        index++
    }
    cells += current.toString()
    return cells
}

fun rosterCsv(students: List<com.sntch.app.data.StudentEntity>): String = buildString {
    appendLine("number,name,section")
    students.sortedWith(compareBy({ it.section }, { it.name })).forEach { student ->
        appendLine(
            listOf(student.number, student.name, student.section).joinToString(",") { csvEscape(it) },
        )
    }
}

fun weekdayShort(iso: String): String = try {
    LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("EEE", Locale.US))
} catch (error: Exception) {
    iso.takeLast(5)
}

fun clockOf(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(shortTimeFormatter)

fun sectionsOf(students: List<com.sntch.app.data.StudentEntity>): List<String> =
    students.map { it.section.trim() }.filter { it.isNotEmpty() }.distinct().sorted()

fun teacherDisplayName(email: String): String {
    val prefix = email.substringBefore('@').replace('.', ' ').replace('_', ' ').trim()
    if (prefix.isBlank()) return "Teacher"
    return prefix.split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .joinToString(" ") { it.replaceFirstChar { char -> char.uppercase() } }
}
