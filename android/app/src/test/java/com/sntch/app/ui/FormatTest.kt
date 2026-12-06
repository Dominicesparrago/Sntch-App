package com.sntch.app.ui

import com.sntch.app.data.StudentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {

    @Test
    fun csvImportSkipsHeaderAndFillsSection() {
        val csv = """
            number,name,section
            001,Ana Cruz,9-A
            002,Ben Lim
            003,Cara Diaz,9-B
        """.trimIndent()

        val parsed = parseRosterCsv(csv, defaultSection = "9-A")

        assertTrue(parsed.ok)
        assertEquals(3, parsed.entries.size)
        assertEquals("9-A", parsed.entries[1].section)
        assertEquals("9-B", parsed.entries[2].section)
        assertTrue(parsed.duplicates.isEmpty())
        assertTrue(parsed.errors.isEmpty())
    }

    @Test
    fun csvImportHandlesQuotedCommasAndEscapedQuotes() {
        val csv = "004,\"Reyes, Maria\",9-A\n005,\"Ana \"\"AJ\"\" Cruz\",9-A"

        val parsed = parseRosterCsv(csv, defaultSection = "")

        assertEquals(2, parsed.entries.size)
        assertEquals("Reyes, Maria", parsed.entries[0].name)
        assertEquals("Ana \"AJ\" Cruz", parsed.entries[1].name)
    }

    @Test
    fun csvImportReportsDuplicatesAndMissingFields() {
        val csv = """
            001,Ana Cruz,9-A
            001,Someone Else,9-A
            001,Ana Again,9-A
            ,No Number,9-A
            006,,9-A
        """.trimIndent()

        val parsed = parseRosterCsv(csv, defaultSection = "9-A", existingNumbers = setOf("002"))

        assertEquals(1, parsed.entries.size)
        assertEquals(listOf("001", "001"), parsed.duplicates)
        assertEquals(2, parsed.errors.size)
        assertTrue(parsed.errors.first().startsWith("Line 4"))
        assertFalse(parsed.errors.first().contains("\n"))
    }

    @Test
    fun rosterCsvRoundTripsThroughTheImporter() {
        val students = listOf(
            StudentEntity(1, "001", "Ana Cruz", "9-A"),
            StudentEntity(2, "002", "Reyes, Maria", "9-B"),
            StudentEntity(3, "003", "Ben \"B\" Lim", "9-A"),
        )

        val csv = rosterCsv(students)
        val parsed = parseRosterCsv(csv, defaultSection = "")

        assertEquals(3, parsed.entries.size)
        assertEquals("Reyes, Maria", parsed.entries.first { it.number == "002" }.name)
        assertEquals("Ben \"B\" Lim", parsed.entries.first { it.number == "003" }.name)
        assertTrue(parsed.duplicates.isEmpty())
        assertTrue(parsed.errors.isEmpty())
    }

    @Test
    fun csvEscapeOnlyQuotesWhenNeeded() {
        assertEquals("Ana Cruz", csvEscape("Ana Cruz"))
        assertEquals("\"Reyes, Maria\"", csvEscape("Reyes, Maria"))
        assertEquals("\"Ben \"\"B\"\" Lim\"", csvEscape("Ben \"B\" Lim"))
    }

    @Test
    fun sectionsAreDistinctTrimmedAndSorted() {
        val students = listOf(
            StudentEntity(1, "001", "Ana", " 9-B "),
            StudentEntity(2, "002", "Ben", "9-A"),
            StudentEntity(3, "003", "Cara", "9-B"),
            StudentEntity(4, "004", "Dan", ""),
        )
        assertEquals(listOf("9-A", "9-B"), sectionsOf(students))
    }

    @Test
    fun statusesAndLabelsFollowThePrototype() {
        assertEquals("Live", statusLabel("live"))
        assertEquals("Published", statusLabel("active"))
        assertEquals("Archived", statusLabel("completed"))
        // The controller's "pending" means a submitted activity waiting for
        // review; unsynced local writes use the pending-sync flag instead.
        assertEquals("Awaiting review", statusLabel("pending"))
        assertEquals("Ready", statusLabel("ready"))
        assertEquals("Unexpected", statusLabel("unexpected"))
    }

    @Test
    fun percentagesAndByteSizesHandleEmptyInput() {
        assertEquals(0, percentOf(0, 0))
        assertEquals(0, percentOf(1, 0))
        assertEquals(50, percentOf(1, 2))
        assertEquals(33, percentOf(1, 3))

        assertEquals("0 KB", formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1 KB", formatBytes(1024))
        assertEquals("1.5 MB", formatBytes((1024L * 1024 * 3) / 2))
    }

    @Test
    fun teacherNameComesFromTheDeviceEmail() {
        assertEquals("Ana Cruz", teacherDisplayName("ana.cruz@school.example"))
        assertEquals("Ben Lim", teacherDisplayName("ben_lim@school.example"))
        assertEquals("Teacher", teacherDisplayName("@school.example"))
    }

    @Test
    fun calendarHelpersFallBackOnBadInput() {
        assertEquals("Mon", weekdayShort("2026-11-16"))
        assertEquals("16", weekdayShort("16"))
        assertEquals("not-a-date", prettyDate("not-a-date"))
        assertEquals(3, wordCount("  one two   three "))
        assertEquals(0, wordCount("   "))
    }

    @Test
    fun shortDurationTextReadsNaturally() {
        assertEquals("0 minutes", durationText(0))
        assertEquals("5 min", durationText(5 * 60_000L))
        assertEquals("1 h, 30 min", durationText(90 * 60_000L))
        assertEquals("2 d, 3 h", durationText((2 * 24 + 3) * 60 * 60_000L))
    }
}
