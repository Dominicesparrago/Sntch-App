package com.sntch.diagnostics.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Centralized safety filter for user-visible diagnostic text. */
internal object DiagnosticText {
    private val sensitiveAssignments = Regex(
        """(?i)\b(password|pin|token|secret|credential|authorization|student|person|name|email|qr|payload)\b(\s*[:=]\s*|\s+)[^\s,;]+"""
    )
    private val url = Regex("""(?i)\b(?:https?|sntch)://\S+""")
    private val longCode = Regex("""\b[A-Za-z0-9_-]{20,}\b""")
    private val typedQr = Regex("""(?i)\bSNTCH?[SA]?\|[A-Za-z0-9_-]+""")
    private val email = Regex("""(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b""")

    fun sanitize(value: String): String {
        var safe = value
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
        safe = url.replace(safe, "[redacted-url]")
        safe = sensitiveAssignments.replace(safe) { "${it.groupValues[1]}=[redacted]" }
        safe = typedQr.replace(safe, "[redacted-qr]")
        safe = email.replace(safe, "[redacted]")
        safe = longCode.replace(safe, "[redacted]")
        return safe.take(240)
    }

    fun timestamp(epochMs: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
        formatter.timeZone = TimeZone.getTimeZone("UTC")
        return formatter.format(Date(epochMs))
    }

    fun exceptionType(failure: Throwable): String =
        failure.javaClass.simpleName
            .takeIf { it.matches(Regex("[A-Za-z0-9_]{1,64}")) }
            ?: "DiagnosticError"
}

/** A copyable, local-only report. It intentionally contains no QR inputs. */
object DiagnosticReport {
    fun export(snapshot: DiagnosticSnapshot, console: List<ConsoleEntry>): String = buildString {
        appendLine("SNTCH diagnostics")
        appendLine("Mode: ${snapshot.mode}")
        snapshot.startedAtMs?.let { appendLine("Started: ${DiagnosticText.timestamp(it)}") }
        appendLine()
        appendLine("Stage results")
        DiagnosticStage.entries.forEach { stage ->
            val result = snapshot.results[stage]
            if (result != null) {
                appendLine("- ${stage.title}: ${result.status} — ${DiagnosticText.sanitize(result.summary)}" +
                    (result.durationMs?.let { " (${it} ms)" } ?: ""))
            }
        }
        appendLine()
        appendLine("Console")
        console.forEach { entry ->
            appendLine(
                "${entry.timestamp} | ${entry.stage.name} | ${DiagnosticText.sanitize(entry.component)} | " +
                    "${DiagnosticText.sanitize(entry.operation)} | ${entry.status}" +
                    (entry.durationMs?.let { " | ${it} ms" } ?: "") +
                    (entry.detail.takeIf(String::isNotBlank)?.let { " | ${DiagnosticText.sanitize(it)}" } ?: "")
            )
        }
    }.trimEnd()
}
