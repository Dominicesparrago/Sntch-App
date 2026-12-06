package com.sntch.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sntch.app.data.ActivityLifecycleRepository
import com.sntch.app.data.ActivityPackageEntity
import com.sntch.app.data.AppPrefs
import com.sntch.app.data.AttendanceEntity
import com.sntch.app.data.ConnectionMonitor
import com.sntch.app.data.ControllerApi
import com.sntch.app.data.ControllerUnreachable
import com.sntch.app.data.DeviceEntity
import com.sntch.app.data.DraftEntity
import com.sntch.app.data.EventEntity
import com.sntch.app.data.ExamAttempt
import com.sntch.app.data.ItemEntity
import com.sntch.app.data.NewQuestion
import com.sntch.app.data.NotificationEntity
import com.sntch.app.data.OutboxEntity
import com.sntch.app.data.PendingSessionDeletion
import com.sntch.app.data.QuestionEntity
import com.sntch.app.data.RosterEntry
import com.sntch.app.data.SessionEntity
import com.sntch.app.data.StudentEntity
import com.sntch.app.data.StudentIntegrityMonitor
import com.sntch.app.data.StudentRepository
import com.sntch.app.data.SubmissionDetail
import com.sntch.app.data.SubmissionEntity
import com.sntch.app.data.TeacherRepository
import com.sntch.app.data.V2RunEntity
import com.sntch.app.data.V2RunState
import com.sntch.app.data.V2SubmissionEntity
import com.sntch.app.data.WorkEntity
import com.sntch.app.design.ToastState
import com.sntch.app.design.initialsOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Shared error phrasing: controller problems are never blamed on the user. */
fun describe(error: Throwable): String = when (error) {
    is com.sntch.app.data.ApiException -> when (error.code) {
        "SESSION_NOT_LIVE" -> "The controller has not started this session yet."
        "LOCKED" -> "This work is already submitted."
        "CONFLICT" -> error.message
        "CAPACITY_REACHED" -> "The controller is full. Remove an old item first."
        "STORAGE_FULL" -> "The controller storage is full."
        else -> error.message
    }
    is ControllerUnreachable -> "Can't reach the controller. Check that this phone is on the SNTCH Wi-Fi network."
    else -> error.message ?: "Something went wrong."
}

class TeacherVm(
    val repo: TeacherRepository,
    val prefs: AppPrefs,
    private val connection: ConnectionMonitor,
    private val api: ControllerApi,
    private val lifecycle: ActivityLifecycleRepository,
) : ViewModel() {

    val students: Flow<List<StudentEntity>> = repo.students()
    val items: Flow<List<ItemEntity>> = repo.items()
    val attendance: Flow<List<AttendanceEntity>> = repo.attendance()
    val sessions: Flow<List<SessionEntity>> = repo.sessions()
    val submissions: Flow<List<SubmissionEntity>> = repo.submissions()
    val events: Flow<List<EventEntity>> = repo.events()
    val device: Flow<DeviceEntity?> = repo.device()
    val outbox: Flow<List<OutboxEntity>> = repo.pending()
    val notifications: Flow<List<NotificationEntity>> = repo.notifications()
    val unreadNotifications: Flow<Int> = repo.unreadNotifications()
    val link = connection.status
    val linkStage = connection.stage
    var retryingLink by mutableStateOf(false)
        private set

    // HTTPS v2 distribution state. The academic item and its answer keys stay
    // local; only the run schedule, package and receipts are synchronized.
    val v2Runs: Flow<List<V2RunEntity>> = lifecycle.runs()
    val v2Receipts: Flow<List<V2SubmissionEntity>> = lifecycle.receipts()
    val v2TeacherPaired: Boolean get() = lifecycle.teacherPaired()
    var v2RunState by mutableStateOf<V2RunState?>(null)
        private set
    var v2Status by mutableStateOf("")
        private set
    var v2Error by mutableStateOf<String?>(null)
        private set
    var v2Busy by mutableStateOf(false)
        private set

    fun distribute(
        item: ItemEntity,
        questions: List<QuestionEntity>,
        startAtMs: Long,
        deadlineAtMs: Long,
        onDistributed: () -> Unit = {},
    ) {
        viewModelScope.launch {
            v2Busy = true
            v2Error = null
            try {
                lifecycle.distribute(item, questions, startAtMs, deadlineAtMs) { v2Status = it }
                v2RunState = runCatching { lifecycle.refreshRun() }.getOrNull()
                onDistributed()
                toast.show("Activity assigned to the classroom. Students can download it now.")
            } catch (failure: Exception) {
                v2Error = describe(failure)
            } finally {
                v2Busy = false
                v2Status = ""
            }
        }
    }

    fun refreshV2Run() {
        viewModelScope.launch {
            try {
                v2RunState = lifecycle.refreshRun()
                v2Error = null
            } catch (failure: Exception) {
                v2Error = describe(failure)
            }
        }
    }

    fun completeV2Run(run: V2RunEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            v2Busy = true
            try {
                lifecycle.completeRun(run)
                v2RunState = runCatching { lifecycle.refreshRun() }.getOrNull()
                onDone()
                toast.show("Run completed. Existing records are kept.")
            } catch (failure: Exception) {
                v2Error = describe(failure)
            } finally {
                v2Busy = false
            }
        }
    }

    fun collectV2Submissions(run: V2RunEntity) {
        viewModelScope.launch {
            v2Busy = true
            v2Error = null
            try {
                val count = lifecycle.collectSubmissions(run) { v2Status = it }
                toast.show(
                    if (count == 0) "No new verified submissions."
                    else "$count submission${if (count == 1) "" else "s"} verified and acknowledged.",
                )
            } catch (failure: Exception) {
                v2Error = describe(failure)
            } finally {
                v2Busy = false
                v2Status = ""
            }
        }
    }

    fun serveV2ActivityRequests(run: V2RunEntity) {
        viewModelScope.launch {
            v2Busy = true
            v2Error = null
            try {
                val count = lifecycle.serveRelayActivityRequests(run) { v2Status = it }
                toast.show(
                    if (count == 0) "No pending activity requests."
                    else "Activity sent to $count student${if (count == 1) "" else "s"}.",
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                v2Error = describe(failure)
            } finally {
                v2Busy = false
                v2Status = ""
            }
        }
    }

    fun collectV2RelaySubmissions(run: V2RunEntity) {
        viewModelScope.launch {
            v2Busy = true
            v2Error = null
            try {
                val count = lifecycle.collectRelaySubmissions(run) { v2Status = it }
                toast.show(
                    if (count == 0) "No new relay submissions."
                    else "$count relay submission${if (count == 1) "" else "s"} verified and collected.",
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                v2Error = describe(failure)
            } finally {
                v2Busy = false
                v2Status = ""
            }
        }
    }

    fun collectV2ArchivedSubmissions() {
        viewModelScope.launch {
            v2Busy = true
            v2Error = null
            try {
                val count = lifecycle.collectArchivedSubmissions { v2Status = it }
                toast.show(
                    if (count == 0) "No recoverable archived submissions."
                    else "$count archived submission${if (count == 1) "" else "s"} recovered and acknowledged.",
                )
            } catch (failure: Exception) {
                v2Error = describe(failure)
            } finally {
                v2Busy = false
                v2Status = ""
            }
        }
    }

    fun markV2Reviewed(submissionId: String) {
        viewModelScope.launch {
            lifecycle.markReviewed(submissionId)
            toast.show("Submission marked reviewed.")
        }
    }

    fun clearV2Error() {
        v2Error = null
    }

    /** Cached, teacher-authored answer keys for an item ("exam:3" / "activity:4"). */
    fun questions(refType: String, refId: Int): Flow<List<QuestionEntity>> =
        repo.questions("$refType:$refId")

    val toast = ToastState()
    var busy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var pendingSessionDeletions by mutableStateOf<List<PendingSessionDeletion>>(emptyList())
        private set
    var sessionDeletionBusyId by mutableStateOf<Int?>(null)
        private set
    var sessionDeletionError by mutableStateOf<String?>(null)
        private set
    var sessionDeletionNotice by mutableStateOf<String?>(null)
        private set

    var section by mutableStateOf("")
    var search by mutableStateOf("")

    /** Local attendance edits before Save; the controller is not touched until saved. */
    var attendanceDraft by mutableStateOf<Map<Int, String>>(emptyMap())
        private set
    private val undoStack = ArrayDeque<Map<Int, String>>()

    val email: String get() = prefs.teacherEmail
    val initials: String get() = if (email.isBlank()) "T" else initialsOf(email.substringBefore('@').replace('.', ' '))

    fun selectSection(value: String) {
        if (value != section) {
            section = value
            attendanceDraft = emptyMap()
            undoStack.clear()
            search = ""
        }
    }

    fun seedAttendance(rows: List<AttendanceEntity>) {
        if (attendanceDraft.isEmpty() && rows.isNotEmpty()) {
            attendanceDraft = rows.associate { it.studentId to it.status }
        }
    }

    fun mark(studentId: Int, status: String) {
        pushUndo()
        attendanceDraft = attendanceDraft + (studentId to status)
    }

    fun markAllPresent(students: List<StudentEntity>) {
        pushUndo()
        attendanceDraft = attendanceDraft + students.associate { it.id to "present" }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        attendanceDraft = previous
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()

    private fun pushUndo() {
        undoStack.addLast(attendanceDraft)
        while (undoStack.size > 20) undoStack.removeFirst()
    }

    fun refresh(showLoader: Boolean = false) {
        viewModelScope.launch {
            if (showLoader) loading = true
            try {
                repo.refresh()
                error = null
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                loading = false
            }
        }
    }

    /**
     * Background poll. Failures are left to the connection banner: a dropped
     * poll must not replace the screen with an error.
     */
    fun poll() {
        if (loading || busy) return
        viewModelScope.launch {
            try {
                repo.refresh()
            } catch (_: Exception) {
            }
        }
    }

    fun signIn(emailInput: String, pin: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            busy = true
            error = null
            try {
                repo.signIn(emailInput, pin)
                onSuccess()
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            repo.signOut()
            toast.show("Signed out.")
        }
    }

    /**
     * Validates a controller address by probing /api/health, then remembers it.
     * Pairing never claims success unless the controller actually answered.
     */
    fun pair(url: String, onPaired: () -> Unit) {
        viewModelScope.launch {
            val clean = url.trim().trimEnd('/')
            busy = true
            error = null
            try {
                if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
                    error = "Enter the controller address, for example http://192.168.4.1."
                    return@launch
                }
                prefs.controllerUrl = clean
                if (connection.probeOnce()) {
                    prefs.paired = true
                    onPaired()
                } else {
                    error = "No controller answered at $clean. Check the address and the SNTCH Wi-Fi network."
                }
            } finally {
                busy = false
            }
        }
    }

    fun setShowCorrect(value: Boolean) {
        viewModelScope.launch {
            try {
                repo.setShowCorrect(value)
                toast.show(if (value) "Answer review enabled for students." else "Answer review hidden from students.")
            } catch (failure: Exception) {
                error = describe(failure)
            }
        }
    }

    /** Removes the controller address, cached roster and tokens from this phone. */
    fun unpair(onDone: () -> Unit) {
        viewModelScope.launch {
            repo.signOut()
            prefs.unpair()
            onDone()
        }
    }

    fun saveAttendance(date: String, onSaved: () -> Unit) {
        val draft = attendanceDraft
        if (draft.isEmpty()) {
            toast.show("Mark at least one student first.")
            return
        }
        viewModelScope.launch {
            busy = true
            try {
                repo.saveAttendance(date, section, draft)
                onSaved()
                toast.show("Attendance saved. It will sync if the controller is offline.")
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    fun markAll(date: String) {
        viewModelScope.launch {
            try {
                repo.markAllPresent(date, section)
            } catch (failure: Exception) {
                error = describe(failure)
            }
        }
    }

    fun addStudents(entries: List<RosterEntry>, onDone: () -> Unit) {
        viewModelScope.launch {
            busy = true
            try {
                repo.upsertRoster(entries)
                onDone()
                toast.show("Roster saved. Pending sync until the controller confirms.")
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    fun createExam(
        title: String,
        instructions: String,
        durationMin: Int,
        passingPct: Int,
        questions: List<NewQuestion>,
        publish: Boolean,
        onDone: (String) -> Unit,
    ) {
        viewModelScope.launch {
            busy = true
            try {
                val key = repo.createExam(title, instructions, section, durationMin, passingPct, questions, publish)
                onDone(key)
                toast.show(if (publish) "Examination queued to publish." else "Draft saved to the outbox.")
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    fun createActivity(
        title: String,
        instructions: String,
        questions: List<NewQuestion>,
        publish: Boolean,
        onDone: (String) -> Unit,
    ) {
        viewModelScope.launch {
            busy = true
            try {
                val key = repo.createActivity(title, instructions, section, publish, questions)
                onDone(key)
                toast.show(if (publish) "Activity queued to publish." else "Draft saved to the outbox.")
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    fun publish(item: ItemEntity) {
        viewModelScope.launch {
            repo.publish(item.kind, item.remoteId)
            toast.show("Publish queued.")
        }
    }

    fun archive(item: ItemEntity) {
        viewModelScope.launch {
            repo.archive(item.kind, item.remoteId)
            toast.show("Archive queued.")
        }
    }

    fun createSession(refType: String, refId: Int, expiresInMin: Int) {
        viewModelScope.launch {
            repo.createSession(refType, refId, expiresInMin)
            toast.show("Session requested. The controller issues the code.")
        }
    }

    fun sessionAction(session: SessionEntity, action: String) {
        viewModelScope.launch {
            repo.sessionAction(session.id, action)
            toast.show(
                when (action) {
                    "end" -> "End queued. Students are disconnected when the controller confirms."
                    "pause" -> "Pause queued."
                    "resume" -> "Resume queued."
                    "start" -> "Start queued."
                    else -> "Queued."
                },
            )
        }
    }

    fun refreshPendingSessionDeletions() {
        viewModelScope.launch {
            sessionDeletionError = null
            try {
                pendingSessionDeletions = repo.pendingSessionDeletions()
            } catch (failure: Exception) {
                sessionDeletionError = describe(failure)
            }
        }
    }

    fun deleteSessionWithBackup(session: SessionEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            sessionDeletionBusyId = session.id
            sessionDeletionError = null
            sessionDeletionNotice = null
            try {
                repo.deleteSessionWithBackup(session.id)
                repo.refresh()
                pendingSessionDeletions = repo.pendingSessionDeletions()
                sessionDeletionNotice = "Backup saved on this device and controller deletion acknowledged."
                toast.show("Session backup saved on this device.")
                onDone()
            } catch (failure: Exception) {
                sessionDeletionError = describe(failure)
                pendingSessionDeletions = runCatching { repo.pendingSessionDeletions() }
                    .getOrDefault(pendingSessionDeletions)
            } finally {
                sessionDeletionBusyId = null
            }
        }
    }

    fun retrySessionDeletionBackup(sessionId: Int) {
        viewModelScope.launch {
            sessionDeletionBusyId = sessionId
            sessionDeletionError = null
            sessionDeletionNotice = null
            try {
                repo.retrySessionDeletionBackup(sessionId)
                repo.refresh()
                pendingSessionDeletions = repo.pendingSessionDeletions()
                sessionDeletionNotice = "Backup saved locally and pending deletion acknowledged."
            } catch (failure: Exception) {
                sessionDeletionError = describe(failure)
            } finally {
                sessionDeletionBusyId = null
            }
        }
    }

    fun cancelSessionDeletion(sessionId: Int) {
        viewModelScope.launch {
            sessionDeletionBusyId = sessionId
            sessionDeletionError = null
            sessionDeletionNotice = null
            try {
                repo.cancelSessionDeletion(sessionId)
                repo.refresh()
                pendingSessionDeletions = repo.pendingSessionDeletions()
                sessionDeletionNotice = "Deletion cancelled. The controller restored the session."
            } catch (failure: Exception) {
                sessionDeletionError = describe(failure)
            } finally {
                sessionDeletionBusyId = null
            }
        }
    }

    fun review(submissionId: Int) {
        viewModelScope.launch {
            repo.reviewSubmission(submissionId)
            toast.show("Review queued.")
        }
    }

    fun loadSubmission(id: Int, onLoaded: (SubmissionDetail) -> Unit, onFailed: (String) -> Unit) {
        viewModelScope.launch {
            try {
                onLoaded(repo.submissionDetail(id))
            } catch (failure: Exception) {
                onFailed(describe(failure))
            }
        }
    }

    fun dismissPending(id: String) {
        viewModelScope.launch {
            repo.dismissOutbox(id)
            toast.show("Pending change dismissed.")
        }
    }

    fun markNotificationRead(id: Long) {
        viewModelScope.launch { repo.markNotificationRead(id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            repo.markAllNotificationsRead()
            toast.show("All notifications marked as read.")
        }
    }

    fun retryLink() {
        if (retryingLink) return
        viewModelScope.launch {
            retryingLink = true
            try {
                connection.retry()
            } finally {
                retryingLink = false
            }
        }
    }

    fun clearError() {
        error = null
    }
}

class StudentVm(
    val repo: StudentRepository,
    val prefs: AppPrefs,
    private val connection: ConnectionMonitor,
    private val integrity: StudentIntegrityMonitor = StudentIntegrityMonitor(repo),
    private val lifecycle: ActivityLifecycleRepository,
) : ViewModel() {

    val work: Flow<List<WorkEntity>> = repo.work()
    val submissions: Flow<List<SubmissionEntity>> = repo.submissions()
    val sessions: Flow<List<SessionEntity>> = repo.sessions()
    val me: Flow<List<StudentEntity>> = repo.me()
    val drafts: Flow<List<DraftEntity>> = repo.drafts()
    val notifications: Flow<List<NotificationEntity>> = repo.notifications()
    val unreadNotifications: Flow<Int> = repo.unreadNotifications()
    val link = connection.status
    val linkStage = connection.stage
    var retryingLink by mutableStateOf(false)
        private set

    // HTTPS v2 classroom package state. Downloading, answering and uploading
    // are distinct local states, so losing connectivity never discards work.
    val v2Packages: Flow<List<ActivityPackageEntity>> = lifecycle.packages()
    var v2Run by mutableStateOf<V2RunState?>(null)
        private set
    var v2Package by mutableStateOf<ActivityPackageEntity?>(null)
        private set
    var v2Status by mutableStateOf("")
        private set
    var v2Error by mutableStateOf<String?>(null)
        private set
    var v2Busy by mutableStateOf(false)
        private set
    private var v2RelayTransfer: Pair<String, String>? = null
    private var acceptedV2RulesKeys by mutableStateOf<Set<String>>(emptySet())

    private fun acceptanceKey(run: V2RunState): String =
        listOf(
            prefs.activeDataProfileId.ifBlank { prefs.studentNumber.trim() },
            run.runId,
            run.activityId,
            run.rulesVersion.toString(),
        ).joinToString("|")

    fun hasAcceptedV2Rules(run: V2RunState): Boolean =
        acceptanceKey(run) in acceptedV2RulesKeys

    private fun recordV2RulesStatus(run: V2RunState, accepted: Boolean) {
        val key = acceptanceKey(run)
        acceptedV2RulesKeys = if (accepted) acceptedV2RulesKeys + key else acceptedV2RulesKeys - key
    }

    suspend fun verifyV2ActivityLocator(
        hardwareId: String,
        classroomId: String,
        runId: String,
        activityId: String,
    ): com.sntch.app.data.VerifiedStudentActivityRun {
        val verified = lifecycle.verifyStudentActivityLocator(hardwareId, classroomId, runId, activityId)
        recordV2RulesStatus(verified.run, verified.rulesAccepted)
        return verified
    }

    fun refreshV2() {
        viewModelScope.launch {
            try {
                val latestRun = lifecycle.availableRun()
                v2Run = latestRun
                latestRun?.let { run -> recordV2RulesStatus(run, lifecycle.hasAcceptedRules(run)) }
                latestRun?.let { run -> v2Package = lifecycle.downloadedPackage(run.activityId) }
                v2Error = null
            } catch (failure: Exception) {
                v2Error = describe(failure)
            }
        }
    }

    fun loadV2Package(activityId: String) {
        viewModelScope.launch {
            val item = lifecycle.downloadedPackage(activityId)
            v2Package = item
            val packageRun = item?.let {
                V2RunState(
                    runId = it.runId,
                    classroomId = it.classroomId,
                    activityId = it.activityId,
                    startAtMs = it.startAtMs,
                    deadlineAtMs = it.deadlineAtMs,
                    rulesVersion = it.rulesVersion,
                    complete = false,
                    ready = 0,
                    phase = "",
                )
            }
            packageRun?.let { run -> recordV2RulesStatus(run, lifecycle.hasAcceptedRules(run)) }
        }
    }

    fun acceptV2Rules(run: V2RunState, accepted: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                lifecycle.acceptRules(run, accepted)
                recordV2RulesStatus(run, accepted)
                v2Error = null
                onDone()
            } catch (failure: Exception) {
                v2Error = describe(failure)
            }
        }
    }

    fun downloadV2(run: V2RunState, rulesAccepted: Boolean, compatible: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            v2Busy = true
            v2Error = null
            try {
                // Record explicit acceptance before requesting any relay lease.
                lifecycle.acceptRules(run, rulesAccepted)
                recordV2RulesStatus(run, rulesAccepted)
                val transferId = v2RelayTransfer
                    ?.takeIf { it.first == run.runId }
                    ?.second
                    ?: lifecycle.requestRelayedActivity(run).also {
                        v2RelayTransfer = run.runId to it
                    }
                v2Status = "Requesting activity from the teacher"
                v2Package = lifecycle.receiveRelayedActivity(
                    run = run,
                    transferId = transferId,
                    rulesAccepted = rulesAccepted,
                    compatible = compatible,
                ) { v2Status = it }
                v2RelayTransfer = null
                onDone()
                toast.show("Activity saved on this device. You can answer offline.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                v2Error = describe(failure)
            } finally {
                v2Busy = false
                v2Status = ""
            }
        }
    }

    fun saveV2Answer(activityId: String, questionId: Int, value: String) {
        viewModelScope.launch {
            try {
                lifecycle.saveAnswer(activityId, questionId, value)
                v2Package = lifecycle.downloadedPackage(activityId)
                v2Error = null
            } catch (failure: Exception) {
                v2Error = describe(failure)
            }
        }
    }

    fun saveV2Text(activityId: String, value: String) {
        viewModelScope.launch {
            try {
                lifecycle.saveText(activityId, value)
                v2Package = lifecycle.downloadedPackage(activityId)
                v2Error = null
            } catch (failure: Exception) {
                v2Error = describe(failure)
            }
        }
    }

    fun submitV2(activityId: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            v2Busy = true
            v2Error = null
            try {
                v2Package = lifecycle.submit(activityId) { v2Status = it }
                onDone()
                toast.show("Submission uploaded. The controller reception is recorded.")
            } catch (failure: Exception) {
                v2Error = describe(failure)
            } finally {
                v2Busy = false
                v2Status = ""
            }
        }
    }

    fun refreshV2Receipt(activityId: String) {
        viewModelScope.launch {
            v2Package = lifecycle.refreshReceipt(activityId) ?: v2Package
            when (v2Package?.state) {
                "confirmed" -> toast.show("Your teacher confirmed the submission receipt.")
                "hardware" -> toast.show("The controller received it. Teacher confirmation is still pending.")
                else -> toast.show("Receipt checked.")
            }
        }
    }

    val toast = ToastState()
    var busy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Preview mode never submits and never writes answers. */
    var preview by mutableStateOf(false)

    var attempt by mutableStateOf<ExamAttempt?>(null)
        private set
    var answers by mutableStateOf<Map<String, Any>>(emptyMap())
        private set
    var activityText by mutableStateOf("")
        private set
    var savedLocallyAt by mutableStateOf(0L)
        private set

    val studentName: String get() = prefs.studentName
    val studentNumber: String get() = prefs.studentNumber
    val section: String get() = prefs.studentSection
    val firstName: String get() = studentName.substringBefore(' ').ifBlank { "Student" }

    fun refresh(showLoader: Boolean = false) {
        viewModelScope.launch {
            if (showLoader) loading = true
            try {
                repo.refresh()
                error = null
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                loading = false
            }
        }
    }

    fun poll() {
        if (loading || busy) return
        viewModelScope.launch {
            try {
                repo.refresh()
            } catch (_: Exception) {
            }
        }
    }

    fun signIn(number: String, code: String, offlineOk: Boolean, onSuccess: (Boolean) -> Unit) {
        viewModelScope.launch {
            busy = true
            error = null
            try {
                repo.signIn(number, code)
                onSuccess(false)
            } catch (failure: Exception) {
                if (failure is ControllerUnreachable && offlineOk && repo.canSignInOffline(number)) {
                    val restored = repo.signInOffline(number)
                    if (restored) {
                        error = "The controller is unreachable. Sign-in used the roster cached on this device. Answers stay on this device until the controller returns."
                        onSuccess(true)
                    } else {
                        error = describe(failure)
                    }
                } else {
                    error = describe(failure)
                }
            } finally {
                busy = false
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            repo.signOut()
            toast.show("Signed out. Unsubmitted answers stay on this device.")
        }
    }

    /** Loads the controller's copy of a submitted answer sheet for review. */
    fun loadSubmission(id: Int, onLoaded: (SubmissionDetail) -> Unit, onFailed: (String) -> Unit) {
        viewModelScope.launch {
            try {
                onLoaded(repo.detail(id))
            } catch (failure: Exception) {
                onFailed(describe(failure))
            }
        }
    }

    fun openExam(examId: Int, onReady: (ExamAttempt) -> Unit) {
        viewModelScope.launch {
            busy = true
            try {
                val attempts = repo.startExam(examId)
                integrity.activate(examId)
                attempt = attempts
                answers = attempts.answers
                onReady(attempts)
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    fun openActivity(key: String, instructions: String) {
        viewModelScope.launch {
            val saved = repo.draftsFor(key)
            activityText = saved.firstOrNull { it.questionId == 0 }?.value.orEmpty()
            if (activityText.isBlank()) activityText = ""
            attempt = null
            answers = emptyMap()
        }
    }

    fun setAnswer(questionId: Int, value: Any, itemKey: String) {
        if (preview) return
        answers = answers + (questionId.toString() to value)
        viewModelScope.launch {
            repo.saveAnswer(itemKey, questionId, value.toString())
            savedLocallyAt = System.currentTimeMillis()
        }
    }

    fun setActivityText(itemKey: String, value: String) {
        if (preview) return
        activityText = value
        viewModelScope.launch {
            repo.saveAnswer(itemKey, 0, value)
            savedLocallyAt = System.currentTimeMillis()
        }
    }

    fun autosave() {
        val current = attempt ?: return
        if (preview) return
        viewModelScope.launch {
            try {
                repo.autosave(current.examId, answers)
            } catch (failure: Exception) {
                // Local drafts remain the source of truth until sync succeeds.
            }
        }
    }

    fun submitExam(item: WorkEntity, onDone: (String) -> Unit) {
        val current = attempt
        if (current == null) {
            toast.show("Start the examination first.")
            return
        }
        viewModelScope.launch {
            busy = true
            try {
                val id = repo.submit(
                    itemKey = item.key,
                    refType = "exam",
                    refId = item.remoteId,
                    title = item.title,
                    answers = answers,
                )
                integrity.finish(current.examId)
                onDone(id)
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    fun submitActivity(item: WorkEntity, onDone: (String) -> Unit) {
        viewModelScope.launch {
            busy = true
            try {
                val id = repo.submit(
                    itemKey = item.key,
                    refType = "activity",
                    refId = item.remoteId,
                    title = item.title,
                    answers = emptyMap(),
                    text = activityText,
                )
                onDone(id)
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    fun retryLink() {
        if (retryingLink) return
        viewModelScope.launch {
            retryingLink = true
            try {
                connection.retry()
            } finally {
                retryingLink = false
            }
        }
    }

    fun reportIntegrity(eventType: String) {
        integrity.report(eventType)
    }

    fun markNotificationRead(id: Long) {
        viewModelScope.launch { repo.markNotificationRead(id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            repo.markAllNotificationsRead()
            toast.show("All notifications marked as read.")
        }
    }

    fun clearError() {
        error = null
    }

    fun loadDraftInto(key: String, attempt: ExamAttempt) {
        viewModelScope.launch {
            val saved = repo.draftsFor(key)
            if (saved.isNotEmpty()) {
                answers = answers + saved.associate { it.questionId.toString() to it.value }
            }
        }
    }

    fun parseClientReceipt(answersJson: String): Int {
        return try {
            JSONObject(answersJson).length()
        } catch (error: Exception) {
            0
        }
    }
}

fun teacherVmFactory(
    container: com.sntch.app.data.AppContainer,
    ownerProfileId: String = container.prefs.activeDataProfileId,
) = androidx.lifecycle.viewmodel.viewModelFactory {
    initializer {
        TeacherVm(
            container.teacherForOwner(ownerProfileId),
            container.prefs,
            container.connection,
            container.api,
            container.activityLifecycleForOwner(ownerProfileId),
        )
    }
}

fun studentVmFactory(
    container: com.sntch.app.data.AppContainer,
    ownerProfileId: String = container.prefs.activeDataProfileId,
) = androidx.lifecycle.viewmodel.viewModelFactory {
    initializer {
        StudentVm(
            container.studentForOwner(ownerProfileId),
            container.prefs,
            container.connection,
            container.studentIntegrityForOwner(ownerProfileId),
            container.activityLifecycleForOwner(ownerProfileId),
        )
    }
}
