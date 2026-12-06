package com.sntch.app.data

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

/**
 * Device-local settings and the credentials the controller issued.
 * The controller is the authority for classroom data; this file only holds
 * what belongs to the phone (address, pairing, session tokens, role).
 */
class AppPrefs(context: Context, private val secrets: SecretStore = DeviceSecretStore(context.applicationContext)) {

    private val prefs = context.getSharedPreferences("sntch-device", Context.MODE_PRIVATE)
    private val contentResolver = context.applicationContext.contentResolver
    private val activeOwnerFlow = MutableStateFlow(prefs.getString("activeDataProfileId", "") ?: "")
    val activeDataProfileIdFlow: StateFlow<String> = activeOwnerFlow.asStateFlow()

    /**
     * Tokens are migrated lazily: encrypted storage is committed before the old
     * preference value is removed. This preserves access if Keystore is
     * unavailable during an upgrade; the next read retries the migration.
     */
    private fun secureToken(name: String, preferenceKey: String): String {
        val legacy = prefs.getString(preferenceKey, null)
        if (!legacy.isNullOrBlank()) {
            if (runCatching { secrets.put(name, legacy) }.isFailure) return ""
            prefs.edit().remove(preferenceKey).commit()
        }
        return runCatching { secrets.get(name).orEmpty() }.getOrElse {
            // Do not silently discard a credential when the Keystore cannot
            // decrypt it. Callers receive an empty session and can re-pair.
            ""
        }
    }

    private fun storeToken(name: String, preferenceKey: String, value: String) {
        if (value.isBlank()) {
            secrets.remove(name)
            prefs.edit().remove(preferenceKey).apply()
        } else {
            secrets.put(name, value)
            prefs.edit().remove(preferenceKey).apply()
        }
    }

    var controllerUrl: String
        get() = prefs.getString("controllerUrl", DEFAULT_URL) ?: DEFAULT_URL
        set(value) = prefs.edit().putString("controllerUrl", value.trim().trimEnd('/')).apply()

    /** Public, operator-supplied v2 identity material; it grants no authority by itself. */
    var controllerTrustJson: String
        get() = prefs.getString("controllerTrustJson", "") ?: ""
        set(value) = prefs.edit().putString("controllerTrustJson", value).apply()

    var controllerCertificatePem: String
        get() = prefs.getString("controllerCertificatePem", "") ?: ""
        set(value) = prefs.edit().putString("controllerCertificatePem", value).apply()

    var paired: Boolean
        get() = prefs.getBoolean("paired", false)
        set(value) = prefs.edit().putBoolean("paired", value).apply()

    var introSeen: Boolean
        get() = prefs.getBoolean("introSeen", false)
        set(value) = prefs.edit().putBoolean("introSeen", value).apply()

    /** "teacher" | "student" | "" */
    var role: String
        get() = prefs.getString("role", "") ?: ""
        @Synchronized
        set(value) = prefs.edit().putString("role", value).apply()

    /** Last unlocked on-device profile, independent of a controller session. */
    var lastLocalRole: String
        get() = prefs.getString("lastLocalRole", "") ?: ""
        set(value) = prefs.edit().putString("lastLocalRole", value).apply()

    var lastLocalAcademicId: String
        get() = prefs.getString("lastLocalAcademicId", "") ?: ""
        set(value) = prefs.edit().putString("lastLocalAcademicId", value.trim()).apply()

    /**
     * Owner of the currently unlocked local profile cache. Blank selects the
     * legacy controller cache; profile IDs select isolated Room databases.
     */
    var activeDataProfileId: String
        get() = activeOwnerFlow.value
        @Synchronized
        set(value) {
            val owner = value.trim()
            if (owner != activeOwnerFlow.value) {
                clearV2TeacherSession()
                clearV2StudentSession()
            }
            prefs.edit().putString("activeDataProfileId", owner).apply()
            activeOwnerFlow.value = owner
        }

    var teacherEmail: String
        get() = prefs.getString("teacherEmail", "") ?: ""
        set(value) = prefs.edit().putString("teacherEmail", value).apply()

    var teacherToken: String
        get() = prefs.getString("teacherToken", "") ?: ""
        set(value) = prefs.edit().putString("teacherToken", value).apply()

    var showCorrect: Boolean
        get() = prefs.getBoolean("showCorrect", true)
        set(value) = prefs.edit().putBoolean("showCorrect", value).apply()

    /** Explicit teacher opt-in before the AI assistant may use cellular data. */
    var aiMobileDataAllowed: Boolean
        get() = prefs.getBoolean("aiMobileDataAllowed", false)
        set(value) = prefs.edit().putBoolean("aiMobileDataAllowed", value).apply()

    /** Retained AI composer state; never contains student records. */
    var aiDraftJson: String
        get() = prefs.getString("aiDraftJson", "") ?: ""
        set(value) = prefs.edit().putString("aiDraftJson", value).apply()

    // ---- HTTPS v2 hardware session (firmware protocol 2) ------------------
    var v2HardwareId: String
        get() = prefs.getString("v2HardwareId", "") ?: ""
        set(value) = prefs.edit().putString("v2HardwareId", value).apply()

    var v2TeacherToken: String
        @Synchronized
        get() = secureToken("v2.teacherToken", "v2TeacherToken")
        @Synchronized
        set(value) = storeToken("v2.teacherToken", "v2TeacherToken", value)

    @Synchronized
    internal fun replaceV2TeacherToken(owner: String, role: String, expectedToken: String, token: String): Boolean {
        if (activeDataProfileId != owner || this.role != role || v2TeacherToken != expectedToken) return false
        v2TeacherToken = token
        return true
    }

    var v2ClassroomId: String
        get() = prefs.getString("v2ClassroomId", "") ?: ""
        set(value) = prefs.edit().putString("v2ClassroomId", value).apply()

    var v2RunId: String
        get() = prefs.getString("v2RunId", "") ?: ""
        set(value) = prefs.edit().putString("v2RunId", value).apply()

    /** Student admission bearer (a teacher-issued grant secret until claimed). */
    var v2StudentBearer: String
        get() = secureToken("v2.studentBearer", "v2StudentBearer")
        set(value) = storeToken("v2.studentBearer", "v2StudentBearer", value)

    /** Wall/monotonic anchor for the current boot; absent means recovery time is unverified. */
    val recoveryClockAnchor: Pair<Long, Long>?
        get() {
            val boot = currentBootCount()
            if (boot < 0 || prefs.getInt("recoveryClockBoot", -1) != boot) return null
            val wall = prefs.getLong("recoveryClockWallMs", 0L)
            val elapsed = prefs.getLong("recoveryClockElapsedMs", -1L)
            val nowElapsed = SystemClock.elapsedRealtime()
            return if (wall > 0L && elapsed >= 0L && nowElapsed >= elapsed) wall to elapsed else null
        }

    fun saveRecoveryClockAnchor(wallTimeMs: Long, elapsedRealtimeMs: Long = SystemClock.elapsedRealtime()) {
        val boot = currentBootCount()
        check(boot >= 0) { "The phone's current boot could not be verified." }
        check(prefs.edit()
            .putInt("recoveryClockBoot", boot)
            .putLong("recoveryClockWallMs", wallTimeMs)
            .putLong("recoveryClockElapsedMs", elapsedRealtimeMs)
            .commit()) { "Recovery clock anchor could not be persisted." }
    }

    fun clearRecoveryClockAnchor() {
        prefs.edit().remove("recoveryClockBoot").remove("recoveryClockWallMs").remove("recoveryClockElapsedMs").apply()
    }

    private fun currentBootCount(): Int = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

    var v2StudentClassroomId: String
        get() = prefs.getString("v2StudentClassroomId", "") ?: ""
        set(value) = prefs.edit().putString("v2StudentClassroomId", value).apply()

    @Synchronized
    fun clearV2TeacherSession() {
        v2TeacherToken = ""
        prefs.edit().remove("v2ClassroomId").remove("v2RunId").apply()
    }

    fun clearV2StudentSession() {
        v2StudentBearer = ""
        prefs.edit().remove("v2StudentClassroomId").apply()
    }

    var studentToken: String
        get() = prefs.getString("studentToken", "") ?: ""
        set(value) = prefs.edit().putString("studentToken", value).apply()

    var studentNumber: String
        get() = prefs.getString("studentNumber", "") ?: ""
        set(value) = prefs.edit().putString("studentNumber", value).apply()

    var studentName: String
        get() = prefs.getString("studentName", "") ?: ""
        set(value) = prefs.edit().putString("studentName", value).apply()

    var studentId: Int
        get() = prefs.getInt("studentId", 0)
        set(value) = prefs.edit().putInt("studentId", value).apply()

    var studentSection: String
        get() = prefs.getString("studentSection", "") ?: ""
        set(value) = prefs.edit().putString("studentSection", value).apply()

    var studentSessionCode: String
        get() = prefs.getString("studentSessionCode", "") ?: ""
        set(value) = prefs.edit().putString("studentSessionCode", value).apply()

    @Synchronized
    fun clearTeacherSession() {
        prefs.edit().remove("teacherToken").putString("role", "").apply()
    }

    fun clearStudentSession() {
        prefs.edit()
            .remove("studentToken")
            .remove("studentNumber")
            .remove("studentName")
            .remove("studentSection")
            .remove("studentId")
            .remove("studentSessionCode")
            .putString("role", "")
            .apply()
    }

    fun unpair() {
        prefs.edit()
            .putBoolean("paired", false)
            .remove("teacherToken")
            .remove("studentToken")
            .apply()
    }

    companion object {
        const val DEFAULT_URL = "http://192.168.4.1"
    }
}

internal suspend fun <T> withProfileOwner(
    ownerProfileId: String?,
    prefs: AppPrefs,
    block: suspend () -> T,
): T = withContext(Dispatchers.IO) {
    if (prefs.activeDataProfileId != ownerProfileId.orEmpty()) {
        throw IllegalStateException("This profile is no longer active.")
    }
    block()
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> AppPrefs.profileScopedFlow(
    ownerProfileId: String?,
    source: Flow<T>,
    deniedValue: T,
): Flow<T> = activeDataProfileIdFlow.flatMapLatest { activeOwner ->
    if (activeOwner == ownerProfileId.orEmpty()) source else flowOf(deniedValue)
}
