package com.sntch.app.data

import java.util.Locale

private val studentDigits = Regex("[0-9]{1,20}")
private val sessionCode = Regex("[A-Z0-9]{8}")
private val legacySessionCode = Regex("SNT-[A-Z0-9]{4}")
private val schoolEmail = Regex("[a-z0-9._+'-]+@[a-z0-9-][a-z0-9.-]*\\.[a-z0-9-]+")

internal fun validStudentNumber(value: String): Boolean = studentDigits.matches(value.trim())
internal fun normalizeSchoolEmail(value: String): String = value.trim().lowercase(Locale.ROOT)
internal fun validSchoolEmail(value: String): Boolean =
    normalizeSchoolEmail(value).let { it.length <= 160 && schoolEmail.matches(it) }

internal fun validSessionCode(value: String): Boolean =
    value.trim().uppercase(Locale.ROOT).let { sessionCode.matches(it) || legacySessionCode.matches(it) }
