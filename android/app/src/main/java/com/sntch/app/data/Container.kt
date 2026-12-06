package com.sntch.app.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

enum class LinkState { Connected, Reconnecting, Offline }

enum class ConnectionStage {
    Checking, Connected, Reconnecting, PermissionRequired, ApprovalRequired, Associating,
    Unavailable, Interrupted, ReachabilityFailed, TlsFailed, IdentityFailed, AuthFailed,
    InvitationExpired, WifiPinRequired, HttpsFailed, WifiUnavailable,
}

data class ConnectionSnapshot(
    val controllerName: String = "",
    val firmware: String = "",
    val ssid: String = "SNTCH-EXAM",
    val apClients: Int? = null,
    val apMaxClients: Int? = null,
    val roleAuthenticated: Boolean = false,
)

class ConnectionFailure(
    val stage: ConnectionStage,
    message: String,
    /** True when the secure controller identity was already verified. */
    val controllerReachable: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Monitors the local controller route. Internet validation is intentionally not involved. */
class ConnectionMonitor(
    probe: (suspend () -> ConnectionSnapshot)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val retryWifi: (((String) -> Unit) -> Unit)? = null,
    initialStatus: Status = Status(),
    stagedProbe: (suspend ((ControllerConnectionStage) -> Unit) -> ConnectionSnapshot)? = null,
    private val stagedRetryProbe: (suspend ((ControllerConnectionStage) -> Unit) -> ConnectionSnapshot)? = null,
) {
    private val runProbe: suspend ((ControllerConnectionStage) -> Unit) -> ConnectionSnapshot =
        stagedProbe ?: requireNotNull(probe) { "A connection probe is required." }.let { simpleProbe ->
            { _ -> simpleProbe() }
        }

    data class Status(
        val state: LinkState = LinkState.Reconnecting,
        val stage: ConnectionStage = ConnectionStage.Checking,
        val detail: String = DEFAULT_CHECKING_DETAIL,
        val latencyMs: Int = 0,
        val controllerName: String = "",
        val firmware: String = "",
        val ssid: String = "",
        val storageUsed: Long = 0,
        val storageTotal: Long = 0,
        val lastReachableMs: Long = 0,
        val apClients: Int? = null,
        val apMaxClients: Int? = null,
        val roleAuthenticated: Boolean = false,
    ) {
        val showBanner: Boolean get() = state == LinkState.Offline

        internal companion object {
            const val DEFAULT_CHECKING_DETAIL = "Checking the secure controller connection."
        }
    }

    private val _status = MutableStateFlow(initialStatus)
    val status: StateFlow<Status> = _status
    private val _stage = MutableStateFlow<ControllerConnectionStage?>(null)
    val stage: StateFlow<ControllerConnectionStage?> = _stage
    private val probeLock = Mutex()
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            while (isActive) {
                probeOnce()
                delay(5_000)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** One immediate secure identity probe. Never uses the phone's internet route. */
    suspend fun probeOnce(): Boolean = checkConnection()

    /** User-requested retry may re-verify role authorization, but never replays screen actions. */
    suspend fun retry(): Boolean = probeLock.withLock {
        val retryProbe = stagedRetryProbe ?: runProbe
        val connected = checkConnectionLocked(retryProbe)
        if (!connected && (_stage.value == ControllerConnectionStage.WIFI ||
                _stage.value == ControllerConnectionStage.REACHABILITY)) {
            val retryStatus = _status.value
            val followUpStarted = java.util.concurrent.atomic.AtomicBoolean()
            retryWifi?.invoke { message ->
                if (message.startsWith("Connected to") || message.startsWith("SNTCH Wi-Fi is already connected")) {
                    if (followUpStarted.compareAndSet(false, true)) {
                        scope.launch {
                            probeLock.withLock { checkConnectionLocked(retryProbe) }
                        }
                    }
                } else {
                    if (!followUpStarted.get() && _status.value.lastReachableMs == retryStatus.lastReachableMs) {
                        acceptWifiStatus(message)
                    }
                }
            }
        }
        connected
    }

    private suspend fun checkConnection(): Boolean = probeLock.withLock { checkConnectionLocked() }

    private suspend fun checkConnectionLocked(
        probe: suspend ((ControllerConnectionStage) -> Unit) -> ConnectionSnapshot = runProbe,
    ): Boolean {
        val started = System.nanoTime()
        val now = System.currentTimeMillis()
        return try {
            _stage.value = ControllerConnectionStage.WIFI
            val snapshot = probe { _stage.value = it }
            _stage.value = ControllerConnectionStage.CONNECTED
            val latency = ((System.nanoTime() - started) / 1_000_000L).toInt().coerceAtLeast(0)
            _status.value = Status(
                state = LinkState.Connected,
                stage = ConnectionStage.Connected,
                detail = if (snapshot.roleAuthenticated) "Authenticated connection over HTTPS v2."
                    else "The controller identity is verified over HTTPS v2. No role session is signed in.",
                latencyMs = latency,
                controllerName = snapshot.controllerName,
                firmware = snapshot.firmware,
                ssid = snapshot.ssid,
                lastReachableMs = now,
                apClients = snapshot.apClients,
                apMaxClients = snapshot.apMaxClients,
                roleAuthenticated = snapshot.roleAuthenticated,
            )
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val issue = failure.toConnectionIssue()
            val failedStage = when (issue.first) {
                ConnectionStage.WifiUnavailable -> ControllerConnectionStage.WIFI
                ConnectionStage.ReachabilityFailed, ConnectionStage.Interrupted -> ControllerConnectionStage.REACHABILITY
                ConnectionStage.HttpsFailed -> ControllerConnectionStage.HTTPS
                ConnectionStage.TlsFailed -> ControllerConnectionStage.TLS
                ConnectionStage.IdentityFailed -> ControllerConnectionStage.IDENTITY
                ConnectionStage.AuthFailed, ConnectionStage.InvitationExpired -> ControllerConnectionStage.AUTHENTICATION
                else -> _stage.value
            }
            _stage.value = failedStage
            val exceptionTypes = generateSequence<Throwable>(failure) { it.cause }.take(5)
                .flatMap { error ->
                    sequenceOf(error.javaClass.simpleName) +
                        (error as? ControllerConnectionException)?.causeTypes.orEmpty().asSequence()
                }.joinToString(" <- ")
            Log.w("SntchConnection", "stage=$failedStage outcome=${issue.first} exceptions=$exceptionTypes")
            val previous = _status.value
            val reached = (failure as? ConnectionFailure)?.controllerReachable == true
            val lastReachable = if (reached) now else previous.lastReachableMs
            val offlineFor = if (lastReachable == 0L) 10_001L else now - lastReachable
            val linkState = when {
                reached -> LinkState.Connected
                offlineFor > 10_000 -> LinkState.Offline
                else -> LinkState.Reconnecting
            }
            if (issue.first == ConnectionStage.WifiUnavailable && previous.stage in setOf(
                    ConnectionStage.ApprovalRequired, ConnectionStage.Associating,
                    ConnectionStage.PermissionRequired, ConnectionStage.WifiPinRequired,
                )
            ) return false
            _status.value = previous.copy(
                state = linkState,
                stage = issue.first,
                detail = issue.second,
                lastReachableMs = lastReachable,
                roleAuthenticated = false,
            )
            false
        }
    }

    private fun acceptWifiStatus(message: String) {
        val stage = when {
            "permission" in message.lowercase() -> ConnectionStage.PermissionRequired
            "already active" in message.lowercase() || "request is already" in message.lowercase() -> ConnectionStage.Associating
            "pin" in message.lowercase() -> ConnectionStage.WifiPinRequired
            message.startsWith("Approve") -> ConnectionStage.ApprovalRequired
            "not approved" in message.lowercase() || "disconnected" in message.lowercase() -> ConnectionStage.Unavailable
            "connected" in message.lowercase() -> ConnectionStage.Associating
            else -> ConnectionStage.Unavailable
        }
        val previous = _status.value
        _stage.value = ControllerConnectionStage.WIFI
        _status.value = previous.copy(
            state = if (stage == ConnectionStage.Associating) LinkState.Reconnecting else previous.state,
            stage = stage,
            detail = message,
        )
    }

    private fun Exception.toConnectionIssue(): Pair<ConnectionStage, String> {
        if (this is ConnectionFailure) return stage to (message ?: "Connection check failed.")
        if (this is ControllerConnectionException) {
            val issue = when (stage) {
                ControllerConnectionStage.WIFI -> ConnectionStage.WifiUnavailable
                ControllerConnectionStage.REACHABILITY -> ConnectionStage.ReachabilityFailed
                ControllerConnectionStage.HTTPS -> ConnectionStage.HttpsFailed
                ControllerConnectionStage.TLS -> ConnectionStage.TlsFailed
                ControllerConnectionStage.IDENTITY -> ConnectionStage.IdentityFailed
                ControllerConnectionStage.AUTHENTICATION -> ConnectionStage.AuthFailed
                ControllerConnectionStage.CONNECTED -> ConnectionStage.Unavailable
            }
            return issue to (message ?: "The secure connection check failed.")
        }
        if (this is SSLException || cause is SSLException) {
            return ConnectionStage.TlsFailed to "TLS verification failed. Check the controller certificate and device time."
        }
        if (this is HardwareApiError) {
            if (code.contains("INVITATION", ignoreCase = true) && code.contains("EXPIRED", ignoreCase = true)) {
                return ConnectionStage.InvitationExpired to "The controller invitation expired. Ask the teacher for a current invitation."
            }
            if (status == 401 || status == 403) {
                return ConnectionStage.AuthFailed to "The saved controller session was rejected. Sign in again."
            }
        }
        if (this is SocketTimeoutException) {
            return ConnectionStage.Interrupted to "The controller request timed out. Retry while connected to SNTCH Wi-Fi."
        }
        if (this is IOException || cause is IOException) {
            return ConnectionStage.ReachabilityFailed to "Cannot reach the controller over SNTCH Wi-Fi. Join its local Wi-Fi network."
        }
        return ConnectionStage.Unavailable to "The controller connection check failed. Retry the secure connection check."
    }
}

/**
 * Tracks the active exam in-process so Activity callbacks can queue lifecycle
 * reports. These reports are hints from the client, never proof of misconduct.
 */
class StudentIntegrityMonitor(private val student: StudentRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastReportAt = mutableMapOf<String, Long>()

    @Volatile
    var activeExamId: Int? = null
        private set

    fun activate(examId: Int) {
        activeExamId = examId
    }

    @Synchronized
    fun report(eventType: String) {
        val examId = activeExamId ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        val reportKey = "$examId:$eventType"
        val last = lastReportAt[reportKey]
        if (last != null && now - last < 5_000) return
        lastReportAt[reportKey] = now
        scope.launch {
            runCatching { student.reportIntegrity(examId, eventType) }
        }
    }

    fun finish(examId: Int) {
        if (activeExamId == examId) activeExamId = null
    }
}

/**
 * Keeps controller-backed academic caches in separate Room files per local
 * profile. The original shared database remains intact as the legacy cache;
 * it is never copied into a profile database because its ownership is unknown.
 */
class ProfileDatabaseStore(context: Context) {
    private val appContext = context.applicationContext
    private val opened = ConcurrentHashMap<String, SntchDatabase>()

    fun open(ownerProfileId: String): SntchDatabase {
        val owner = ownerProfileId.trim()
        require(owner.isNotBlank()) { "A local profile ID is required for a scoped database." }
        return opened.computeIfAbsent(owner) {
            SntchDatabase.open(appContext, databaseName(owner))
        }
    }

    internal fun databaseName(ownerProfileId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(ownerProfileId.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        return "sntch-profile-$digest.db"
    }
}

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    init {
        SessionWifiConnector.initialize(appContext)
    }
    val prefs = AppPrefs(context)
    val secrets = DeviceSecretStore(context)
    val db = SntchDatabase.open(context)
    private val profileDatabases = ProfileDatabaseStore(appContext)
    val api = ControllerApi({ prefs.controllerUrl })
    val hardwareV2 = HardwareV2Repository(
        prefs = prefs,
        installationId = { secrets.getOrCreateHex("v2.installation", 16) },
        installationKey = { secrets.getOrCreateHex("v2.installationKey", 32) },
    )
    private suspend fun probeConnection(
        retryTeacher: Boolean,
        onStage: (ControllerConnectionStage) -> Unit,
    ): ConnectionSnapshot {
        val capabilities = hardwareV2.verifyControllerIdentity(onStage)
        onStage(ControllerConnectionStage.AUTHENTICATION)
        val authenticated = try {
            hardwareV2.verifySavedRole(retryTeacher)
        } catch (failure: HardwareApiError) {
            val (stage, detail) = when {
                failure.code == "PAIR_DENIED" ->
                    ConnectionStage.AuthFailed to "Open Classroom hardware and scan the current CONTROL QR to sign in."
                failure.code == "PAIR_RATE_LIMITED" ->
                    ConnectionStage.AuthFailed to "Pairing is temporarily rate limited. Wait one minute before retrying."
                prefs.role == "teacher" && (failure.status == 401 || failure.status == 403) ->
                    ConnectionStage.AuthFailed to "The saved sign-in was rejected. Retry or open Classroom hardware to sign in."
                failure.status == 401 || failure.status == 403 ->
                    ConnectionStage.AuthFailed to "The saved controller sign-in was rejected. Join the classroom again."
                failure.code.contains("INVITATION", true) && failure.code.contains("EXPIRED", true) ->
                    ConnectionStage.InvitationExpired to "The controller invitation expired. Ask the teacher for a current invitation."
                else -> ConnectionStage.Unavailable to "The controller could not verify the saved role session."
            }
            throw ConnectionFailure(stage, detail, controllerReachable = true, cause = failure)
        }
        return ConnectionSnapshot(
            controllerName = "SNTCH controller",
            firmware = "v${capabilities.protocol}",
            ssid = "SNTCH-EXAM",
            roleAuthenticated = authenticated,
        )
    }

    val connection = ConnectionMonitor(
        stagedProbe = { onStage -> probeConnection(retryTeacher = false, onStage = onStage) },
        stagedRetryProbe = { onStage -> probeConnection(retryTeacher = true, onStage = onStage) },
        retryWifi = { onStatus -> SessionWifiConnector.retry(appContext, onStatus) },
    )
    val activityLifecycle = ActivityLifecycleRepository(prefs, db, hardwareV2)
    val profiles = ProfileRepository(context, db.profiles())
    val teacher = TeacherRepository(context, api, db, prefs)
    val student = StudentRepository(context, api, db, prefs)
    val studentIntegrity = StudentIntegrityMonitor(student)
    val outbox = OutboxRunner(db, api, prefs, teacher, student)

    fun databaseForProfile(profileId: String): SntchDatabase = profileDatabases.open(profileId)

    fun teacherForOwner(profileId: String): TeacherRepository =
        if (profileId.isBlank()) teacher else teacherForProfile(profileId)

    fun teacherForProfile(profileId: String): TeacherRepository =
        TeacherRepository(appContext, api, databaseForProfile(profileId), prefs, profileId)

    fun studentForOwner(profileId: String): StudentRepository =
        if (profileId.isBlank()) student else studentForProfile(profileId)

    fun studentForProfile(profileId: String): StudentRepository =
        StudentRepository(appContext, api, databaseForProfile(profileId), prefs, profileId)

    fun activityLifecycleForOwner(profileId: String): ActivityLifecycleRepository =
        if (profileId.isBlank()) activityLifecycle else activityLifecycleForProfile(profileId)

    fun activityLifecycleForProfile(profileId: String): ActivityLifecycleRepository =
        ActivityLifecycleRepository(prefs, databaseForProfile(profileId), hardwareV2, profileId)

    fun studentIntegrityForOwner(profileId: String): StudentIntegrityMonitor =
        StudentIntegrityMonitor(studentForOwner(profileId))

    fun outboxForActiveOwner(): OutboxRunner {
        val owner = prefs.activeDataProfileId
        if (owner.isBlank()) return outbox
        val scopedDb = databaseForProfile(owner)
        return OutboxRunner(
            scopedDb,
            api,
            prefs,
            TeacherRepository(appContext, api, scopedDb, prefs, owner),
            StudentRepository(appContext, api, scopedDb, prefs, owner),
            owner,
        )
    }

    init {
        seedProvisionedControllerTrust(context, prefs)
        connection.start()
    }
}

internal fun seedProvisionedControllerTrust(context: Context, prefs: AppPrefs) {
    runCatching {
        // The bundle is an initial trust bootstrap. Preserve trust explicitly
        // imported later (for example, after an administrator rotates a cert).
        if (prefs.controllerTrustJson.isNotBlank() || prefs.controllerCertificatePem.isNotBlank()) return
        val envelope = context.assets.open("controller-trust.local.json")
            .bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        require(envelope.optString("type") == "sntch-controller-trust")
        require(envelope.optInt("version", -1) == 1)
        val trust = requireNotNull(envelope.optJSONObject("trust"))
        val certificatePem = envelope.optString("certificatePem")
        val parsed = ControllerTrust.parse(trust, certificatePem)
        if (prefs.v2HardwareId.isNotBlank() && prefs.v2HardwareId != parsed.hardwareId) {
            prefs.clearV2TeacherSession()
            prefs.clearV2StudentSession()
            prefs.clearRecoveryClockAnchor()
        }
        prefs.controllerTrustJson = trust.toString()
        prefs.controllerCertificatePem = certificatePem
        prefs.v2HardwareId = parsed.hardwareId
    }
}
