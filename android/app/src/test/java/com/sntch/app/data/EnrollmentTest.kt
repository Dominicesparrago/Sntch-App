package com.sntch.app.data

import com.sntch.app.ui.parseRosterCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrollmentTest {
    @Test
    fun codeAcceptsNewFormatAndExistingControllerCodes() {
        assertTrue(validSessionCode(" snt4f7q2 "))
        assertTrue(validSessionCode("SNT-VDU8"))
        assertFalse(validSessionCode("SNT+VDU8"))
        assertFalse(validSessionCode("SNTVDU8"))
        assertFalse(validSessionCode("SNTVDU822"))
    }

    @Test
    fun rosterImportRequiresEmailAndPreservesExactNumbers() {
        val preview = parseRosterCsv(
            """
            number,name,section,email
            007,Ana Cruz,9-A,ANA@SCHOOL.EDU
            S-001,Existing Student,,existing@school.edu
            X-001,New legacy format,9-A,new@school.edu
            002,Missing email,9-A,
            007,Duplicate,9-A,duplicate@school.edu
            """.trimIndent(),
            "9-A", setOf("S-001"), requireEmail = true,
        )
        assertEquals(listOf("007", "S-001"), preview.entries.map { it.number })
        assertEquals("ana@school.edu", preview.entries.first().email)
        assertEquals(listOf("007"), preview.duplicates)
        assertEquals(2, preview.errors.size)
        assertFalse(validStudentNumber("S-001"))
    }
}
