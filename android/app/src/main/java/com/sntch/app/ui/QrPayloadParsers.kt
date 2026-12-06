package com.sntch.app.ui

import com.sntch.app.data.validSessionCode
import java.net.URI
import java.util.Locale
import org.json.JSONObject

/** Shared, UI-independent SNTCH parsers compiled by both the main app and diagnostics. */
fun parsePairingPayload(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    if (text.startsWith("http://") || text.startsWith("https://")) return text.trimEnd('/')
    if (text.startsWith("sntch://", ignoreCase = true)) {
        val query = text.substringAfter('?', "")
        val url = query.split('&')
            .mapNotNull { part ->
                val key = part.substringBefore('=', "")
                if (key == "url" || key == "address") {
                    part.substringAfter('=', "").takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
            .firstOrNull()
        return url?.let { java.net.URLDecoder.decode(it, "UTF-8") }?.trimEnd('/')
    }
    if (text.startsWith("{")) {
        return runCatching {
            JSONObject(text).optString("url").takeIf { it.isNotBlank() }?.trimEnd('/')
        }.getOrNull()
    }
    return null
}

/** A v2 QR is an expiring locator/invitation, never TLS trust or identity proof. */
data class HardwarePairingInvitation(
    val hardwareId: String,
    val invitation: String,
    val pin: String? = null,
)

fun parseHardwarePairingInvitation(raw: String): HardwarePairingInvitation? = runCatching {
    val uri = URI(raw.trim())
    if (!uri.scheme.equals("sntch", ignoreCase = true) || !uri.host.equals("pair", ignoreCase = true)) {
        return null
    }
    if (uri.rawUserInfo != null || uri.port != -1 || uri.rawFragment != null) return null
    val parts = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
    if (parts.size != 3 || parts[0] != "v2") return null
    val hardwareId = parts[1]
    val invitation = parts[2]
    if (!hardwareId.matches(Regex("[A-Za-z0-9_-]{1,32}"))) return null
    if (!invitation.matches(Regex("[0-9a-f]{16}"))) return null
    val pin = uri.rawQuery?.let { query ->
        if (!query.startsWith("pin=") || query.count { it == '&' || it == '=' } != 1) return null
        query.substringAfter("pin=").takeIf { it.matches(Regex("[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{8}")) }
            ?: return null
    }
    HardwarePairingInvitation(hardwareId, invitation, pin)
}.getOrNull()

fun sessionQrPayload(code: String): String? =
    code.trim().uppercase(Locale.ROOT)
        .takeIf(::validSessionCode)
        ?.let { "SNTCHS|$it" }

fun parseLegacySessionQr(raw: String): String? {
    val match = Regex("^SNTCHS\\|([A-Z0-9]{8}|SNT-[A-Z0-9]{4})$")
        .matchEntire(raw.trim().uppercase(Locale.ROOT)) ?: return null
    return match.groupValues[1].takeIf(::validSessionCode)
}

fun activityQrPayload(code: String): String? =
    code.trim().uppercase(Locale.ROOT)
        .takeIf { it.matches(Regex("SNT[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{5}")) }
        ?.let { "SNTCHA|$it" }

fun parseActivityAccessQr(raw: String): String? {
    val match = Regex("^SNTCHA\\|(SNT[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{5})$")
        .matchEntire(raw.trim().uppercase(Locale.ROOT)) ?: return null
    return match.groupValues[1]
}

data class ControllerTrustQrBundle(
    val trustJson: String,
    val certificatePem: String,
    val hardwareId: String,
)

/** Public trust QR data remains untrusted until live certificate and identity verification. */
fun parseControllerTrustQr(raw: String): ControllerTrustQrBundle? = runCatching {
    val text = raw.trim()
    require(text.length in 1..3_000)
    val envelope = JSONObject(text)
    require(envelope.optString("type") == "sntch-controller-trust")
    require(envelope.optInt("version", -1) == 1)
    val trust = requireNotNull(envelope.optJSONObject("trust"))
    require(trust.optInt("version", -1) == 1)
    val hardwareId = trust.optString("hardwareId")
    require(hardwareId.matches(Regex("[A-Za-z0-9_-]{1,32}")))
    val certificatePem = envelope.optString("certificatePem")
    require(certificatePem.length in 1..2_000)
    require(certificatePem.startsWith("-----BEGIN CERTIFICATE-----"))
    require(!certificatePem.contains("PRIVATE KEY", ignoreCase = true))
    ControllerTrustQrBundle(trust.toString(), certificatePem, hardwareId)
}.getOrNull()

data class ActivityRunLocator(
    val hardwareId: String,
    val classroomId: String,
    val runId: String,
    val activityId: String,
)

fun parseActivityRunLocator(raw: String): ActivityRunLocator? = runCatching {
    require(raw.length in 1..256 && raw == raw.trim())
    val uri = URI(raw)
    require(uri.scheme == "sntch" && uri.host == "activity")
    require(uri.rawUserInfo == null && uri.port == -1)
    require(uri.rawQuery == null && uri.rawFragment == null)
    val rawPath = uri.rawPath ?: error("Missing locator path")
    require('%' !in rawPath && rawPath == uri.path)
    val parts = rawPath.split('/')
    require(parts.size == 6 && parts[0].isEmpty() && parts[1] == "v2")
    val ids = parts.drop(2)
    require(ids.all { it.matches(LOCATOR_ID) })
    ActivityRunLocator(ids[0], ids[1], ids[2], ids[3])
}.getOrNull()

fun parseSessionAdmissionQr(raw: String): Pair<String, String>? {
    val parts = raw.trim().split('|')
    if (parts.size != 3 || parts[0] != "SNTCH2") return null
    if (!parts[1].matches(Regex("[A-Za-z0-9_-]{1,32}"))) return null
    if (!parts[2].matches(Regex("[0-9a-f]{64}"))) return null
    return parts[1] to parts[2]
}

private val LOCATOR_ID = Regex("[A-Za-z0-9_-]{1,32}")
