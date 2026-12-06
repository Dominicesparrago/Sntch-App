package com.sntch.app.ui.student

import android.Manifest
import android.graphics.BitmapFactory
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sntch.app.data.ActivityPackage
import com.sntch.app.data.ActivityPackageEntity
import com.sntch.app.data.V2RunState
import com.sntch.app.data.VerifiedStudentActivityRun
import com.sntch.app.data.activityScheduleNow
import com.sntch.app.design.Sn
import com.sntch.app.design.ConfirmSheet
import com.sntch.app.design.ErrorState
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Notice
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.SntchField
import com.sntch.app.ui.StudentVm
import com.sntch.app.ui.CameraQrPreview
import com.sntch.app.ui.QrScannerFrame
import com.sntch.app.ui.parseActivityRunLocator
import com.sntch.app.ui.clockOf
import com.sntch.app.ui.countdownText
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Base64

/**
 * Native student workflow for the currently supported HTTPS v2 package shape.
 * Package bytes have already passed repository verification before they are
 * stored locally; this screen never fabricates questions or sample media.
 */
@Composable
fun V2ActivitiesScreen(
    vm: StudentVm,
    onBack: () -> Unit,
    verifyActivityLocator: suspend (String, String, String, String) -> VerifiedStudentActivityRun = { _, _, _, _ ->
        error("Fresh authenticated activity verification is not connected.")
    },
) {
    val packages by vm.v2Packages.collectAsState(initial = emptyList())
    var verifiedQrRun by remember { mutableStateOf<VerifiedStudentActivityRun?>(null) }
    val run = verifiedQrRun?.run ?: vm.v2Run
    val packageForRun = packages.firstOrNull { it.activityId == run?.activityId }
    var selectedActivity by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedPackage = packages.firstOrNull { it.activityId == selectedActivity }
    var scanningActivity by rememberSaveable { mutableStateOf(false) }
    var verifyingActivity by rememberSaveable { mutableStateOf(false) }
    var scanError by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        if (granted) scanningActivity = true
        else scanError = "Camera access is off. Check the classroom activity list instead."
    }

    LaunchedEffect(Unit) { vm.refreshV2() }
    LaunchedEffect(selectedPackage?.activityId) {
        selectedPackage?.let { vm.loadV2Package(it.activityId) }
    }

    BackHandler(enabled = scanningActivity || verifyingActivity) {
        scanningActivity = false
        verifyingActivity = false
    }
    if (scanningActivity) {
        StudentView {
            StudentTop("Scan ACTIVITY QR", onBack = { scanningActivity = false })
            StudentHeader(
                "Open an assigned activity",
                "The QR is only a public locator. Your signed-in classroom run is checked before activity access.",
            )
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f)
                    .background(Sn.Ink, RoundedCornerShape(20.dp)),
            ) {
                if (cameraGranted) {
                    CameraQrPreview(
                        onCode = { raw ->
                            if (scanningActivity) {
                                val locator = parseActivityRunLocator(raw)
                                if (locator == null) {
                                    scanError =
                                        "This is not a valid ACTIVITY locator. SESSION QRs are for classroom admission; CONTROL QRs are not accepted here."
                                } else {
                                    scanningActivity = false
                                    verifyingActivity = true
                                    scanError = null
                                    verifiedQrRun = null
                                    coroutineScope.launch {
                                        try {
                                            val verified = verifyActivityLocator(
                                                locator.hardwareId,
                                                locator.classroomId,
                                                locator.runId,
                                                locator.activityId,
                                            )
                                            verifiedQrRun = verified
                                            selectedActivity = verified.run.activityId
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            scanError = failure.message?.takeIf(String::isNotBlank)
                                                ?: "Could not verify this activity with the classroom. Reconnect and try again."
                                        } finally {
                                            verifyingActivity = false
                                        }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                QrScannerFrame(cameraGranted, Modifier.fillMaxSize())
            }
            Text(scanError ?: "Scan the ACTIVITY locator shown for your classroom run.", style = StudentHelp)
            if (!cameraGranted) {
                PrimaryButton("Allow camera", onClick = { cameraPermission.launch(Manifest.permission.CAMERA) })
            }
            GhostButton("Cancel", onClick = { scanningActivity = false })
        }
        return
    }

    if (verifyingActivity) {
        StudentView {
            StudentTop("Verify activity", onBack = { verifyingActivity = false })
            StudentHeader("Checking classroom access", "Verifying the locator against the signed-in student’s current HTTPS run.")
            Notice("The QR does not grant access or start a run.")
        }
        return
    }

    if (verifiedQrRun?.let {
            selectedActivity == it.run.activityId &&
                !it.rulesAccepted &&
                !vm.hasAcceptedV2Rules(it.run)
        } == true
    ) {
        val verified = requireNotNull(verifiedQrRun)
        V2RulesConfirmation(
            vm = vm,
            run = verified.run,
            title = selectedPackage?.title.orEmpty(),
            instructions = selectedPackage?.instructions.orEmpty(),
            onDismiss = {
                selectedActivity = null
                verifiedQrRun = null
            },
        ) {
            verifiedQrRun = verified.copy(rulesAccepted = true)
            selectedActivity = verified.run.activityId
        }
        return
    }

    if (selectedPackage != null) {
        val packageRun = V2RunState(
            runId = selectedPackage.runId,
            classroomId = selectedPackage.classroomId,
            activityId = selectedPackage.activityId,
            startAtMs = selectedPackage.startAtMs,
            deadlineAtMs = selectedPackage.deadlineAtMs,
            rulesVersion = selectedPackage.rulesVersion,
            complete = false,
            ready = 0,
            phase = "",
        )
        if (!vm.hasAcceptedV2Rules(packageRun)) {
            V2RulesConfirmation(
                vm = vm,
                run = packageRun,
                title = selectedPackage.title,
                instructions = selectedPackage.instructions,
                alreadyDownloaded = selectedPackage.state != "receiving",
                onDismiss = { selectedActivity = null },
            ) {
                selectedActivity = selectedPackage.activityId
            }
            return
        }
        V2WorkScreen(
            vm = vm,
            item = selectedPackage,
            onExit = onBack,
        )
        return
    }

    if (run != null && selectedActivity == run.activityId &&
        (packageForRun == null || packageForRun.state == "receiving") &&
        !vm.hasAcceptedV2Rules(run)
    ) {
        V2RulesConfirmation(
            vm = vm,
            run = run,
            title = packageForRun?.title.orEmpty(),
            instructions = packageForRun?.instructions.orEmpty(),
            onDismiss = { selectedActivity = null },
        ) {
            selectedActivity = run.activityId
        }
        return
    }

    StudentView {
        StudentTop("Activities", onBack)
        StudentHeader("Classroom activities", "Download verified work, answer offline and keep a local copy.")
        GhostButton("Scan ACTIVITY QR", onClick = {
            scanError = null
            cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (cameraGranted) scanningActivity = true
            else cameraPermission.launch(Manifest.permission.CAMERA)
        })
        scanError?.let { ErrorText(it) }
        vm.v2Error?.let { ErrorText(it) }
        if (run == null) {
            StudentList {
                StudentRow("Available activity", subtitle = "Checking the joined classroom for its current run.")
            }
            if (!vm.v2Busy) {
                PrimaryButton("Check for activity", onClick = { vm.refreshV2() })
            } else {
                Notice("Checking classroom availability…")
            }
        } else if (run.complete) {
            Notice("This classroom run is complete. Any saved answers remain on this device.")
        } else if (packageForRun == null || packageForRun.state == "receiving") {
            StudentHeader(
                if (packageForRun?.state == "receiving") "Resume activity download"
                else "Activity ready to download",
                if (packageForRun?.state == "receiving")
                    "Verified chunks are safely staged on this device. Reconnect to continue."
                else "The package is not saved on this device yet.",
            )
            StudentList {
                StudentRow("Schedule", value = "${clockOf(run.startAtMs)} – ${clockOf(run.deadlineAtMs)}")
                StudentRow("Rules version", value = run.rulesVersion.toString(), divider = true)
            }
            Notice("The teacher phone serves the package. The controller relays bounded chunks; answer keys are not included.")
            if (vm.v2Status.isNotBlank()) Notice(vm.v2Status)
            PrimaryButton(
                if (verifiedQrRun?.rulesAccepted == true || vm.hasAcceptedV2Rules(run))
                    "Continue to activity download"
                else "Review rules and request activity",
                onClick = {
                    if (verifiedQrRun?.rulesAccepted == true || vm.hasAcceptedV2Rules(run)) {
                        vm.downloadV2(run, rulesAccepted = true, compatible = true)
                    } else {
                        selectedActivity = run.activityId
                    }
                },
                enabled = !vm.v2Busy,
            )
        }

        if (packages.isNotEmpty()) {
            StudentSection("Saved on this device")
            StudentList {
                packages.forEachIndexed { index, item ->
                    StudentRow(
                        title = item.title.ifBlank { "Classroom activity" },
                        subtitle = when (item.state) {
                            "ready" -> "Downloaded · verified · ${item.crc32.uppercase()}"
                            "uploading" -> "Finalized · upload in progress"
                            "hardware" -> "Controller received · teacher receipt pending"
                            "confirmed" -> "Teacher receipt confirmed"
                            else -> item.state.replaceFirstChar(Char::uppercase)
                        },
                        value = if (item.deadlineAtMs > 0) "Due ${clockOf(item.deadlineAtMs)}" else null,
                        divider = index > 0,
                        onClick = { if (item.state != "receiving") selectedActivity = item.activityId },
                    )
                }
            }
        }
    }

}

@Composable
private fun V2RulesConfirmation(
    vm: StudentVm,
    run: com.sntch.app.data.V2RunState,
    title: String,
    instructions: String,
    alreadyDownloaded: Boolean = false,
    onDismiss: () -> Unit,
    onDownloaded: () -> Unit,
) {
    var accepted by rememberSaveable(run.runId) { mutableStateOf(false) }
    StudentView {
        StudentTop("Activity agreement", onBack = onDismiss)
        StudentHeader(
            title.ifBlank { "Before you begin" },
            instructions.ifBlank { "Review the schedule and how your work is handled before continuing." },
        )
        StudentList {
            StudentRow("Start", value = clockOf(run.startAtMs))
            StudentRow("Deadline", value = clockOf(run.deadlineAtMs), divider = true)
            StudentRow("Rules version", value = run.rulesVersion.toString(), divider = true)
            StudentRow("Local storage", value = "Answers are saved on this device as you work.", divider = true)
            StudentRow("Submission", value = "Your answers are sent through the authenticated classroom connection when you submit.", divider = true)
        }
        Notice(
            "Integrity and data events: the classroom receives your activity package and submitted answers. " +
                "This app does not claim that your screen is locked or recorded.",
        )
        Notice(
            "Connectivity: you need a connection to receive the activity and send your submission. " +
                "Saved answers stay on this device while offline; retries reuse the saved submission.",
        )
        StudentSection("Support and safe exit")
        Text(
            "If you need an accommodation or something is unclear, ask your teacher before continuing. " +
                "You can safely return now; saved answers are kept and this does not submit them.",
            style = StudentHelp,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = accepted, onCheckedChange = { accepted = it })
            Text("I have read and accept the rules for this activity.", style = StudentHelp)
        }
        vm.v2Status.takeIf(String::isNotBlank)?.let { Notice(it) }
        vm.v2Error?.let { ErrorText(it) }
        PrimaryButton(
            "Accept / Continue",
            onClick = {
                if (alreadyDownloaded) {
                    vm.acceptV2Rules(run, accepted, onDone = onDownloaded)
                } else {
                    vm.downloadV2(run, accepted, compatible = true, onDone = onDownloaded)
                }
            },
            enabled = accepted && !vm.v2Busy,
            loading = vm.v2Busy,
        )
        GhostButton("Cancel / Return safely", onClick = onDismiss)
    }
}

@Composable
private fun V2WorkScreen(
    vm: StudentVm,
    item: ActivityPackageEntity,
    onExit: () -> Unit,
) {
    val decoded = remember(item.payloadJson) {
        runCatching { ActivityPackage.decode(item.payloadJson) }.getOrNull()
    }
    val answers = remember(item.answersJson) {
        runCatching {
            val json = JSONObject(item.answersJson)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, json.optString(key))
                }
            }
        }.getOrDefault(emptyMap())
    }
    var questionIndex by rememberSaveable(item.activityId) { mutableIntStateOf(0) }
    var confirmExit by remember { mutableStateOf(false) }
    var reviewMode by rememberSaveable(item.activityId) { mutableStateOf(false) }
    var confirmSubmit by remember { mutableStateOf(false) }
    var clockUncertain by remember(item.scheduleAnchorWallMs, item.scheduleAnchorElapsedMs) {
        mutableStateOf(true)
    }
    var now by remember(item.deadlineAtMs) { mutableLongStateOf(0L) }
    val beforeStart = now < item.startAtMs
    val expired = now >= item.deadlineAtMs
    val canEdit = item.state == "ready" && !clockUncertain && !beforeStart && !expired
    val questions = decoded?.questions.orEmpty()
    val safeIndex = questionIndex.coerceIn(0, (questions.lastIndex).coerceAtLeast(0))

    LaunchedEffect(item.deadlineAtMs, item.startAtMs, item.scheduleAnchorWallMs, item.scheduleAnchorElapsedMs) {
        while (true) {
            runCatching {
                activityScheduleNow(
                    wallAnchorMs = item.scheduleAnchorWallMs,
                    elapsedAnchorMs = item.scheduleAnchorElapsedMs,
                    elapsedNowMs = SystemClock.elapsedRealtime(),
                    wallNowMs = System.currentTimeMillis(),
                )
            }.onSuccess { scheduleNow ->
                now = scheduleNow
                clockUncertain = false
            }.onFailure {
                clockUncertain = true
            }
            delay(1_000)
        }
    }
    BackHandler { confirmExit = true }

    StudentView {
        StudentTop("Activity", onBack = { confirmExit = true })
        StudentHeader(item.title.ifBlank { "Classroom activity" }, item.instructions.takeIf(String::isNotBlank))
        StudentList {
            StudentRow("Package", value = "Downloaded · verified")
            StudentRow("Deadline", value = clockOf(item.deadlineAtMs), divider = true)
            StudentRow("Local save", value = clockOf(item.updatedAtMs), divider = true)
        }
        if (clockUncertain) {
            Notice("The activity clock cannot be verified. Keep this screen and your saved work; ask your teacher to verify the schedule.")
        }
        when {
            item.state == "confirmed" -> Notice("Teacher receipt confirmed. This submission is finalized.")
            item.state == "delivered" -> Notice("Teacher delivery is recorded. Final receipt confirmation is still pending.")
            item.state == "hardware" -> Notice("Controller receipt recorded. Teacher confirmation is still pending.")
            item.state == "uploading" -> Notice("Submission is finalized and uploading. Keep this local copy; retry after checking the receipt.")
            beforeStart -> Notice("This activity is scheduled to start at ${clockOf(item.startAtMs)}. Answers are not editable yet.")
            expired -> Notice("The deadline passed. This device will not start a new submission now. Saved answers remain here; ask your teacher about recovery.")
            else -> Notice("Offline answering is available. Answers save locally as you go.")
        }
        if (decoded == null) {
            ErrorState("This saved package cannot be opened.", onRetry = { vm.loadV2Package(item.activityId) })
            return@StudentView
        }
        if (reviewMode) {
            StudentHeader("Review your answers", "Finalizing locks this submission. Your local copy is retained.")
            if (questions.isEmpty()) {
                StudentList { StudentRow("Your response", subtitle = item.text.ifBlank { "No answer" }) }
            } else {
                StudentList {
                    questions.forEachIndexed { index, question ->
                        val answer = if (question.isMultipleChoice) {
                            answers[question.id.toString()]?.toIntOrNull()
                                ?.let { question.options.getOrNull(it) }.orEmpty()
                        } else answers[question.id.toString()].orEmpty()
                        StudentRow(
                            "${index + 1}. ${question.prompt}",
                            subtitle = answer.ifBlank { "Not answered" },
                            divider = index > 0,
                            onClick = { questionIndex = index; reviewMode = false },
                        )
                    }
                }
            }
            PrimaryButton(
                "Finalize and submit",
                onClick = { confirmSubmit = true },
                enabled = !beforeStart && !expired && !clockUncertain && !vm.v2Busy,
            )
            GhostButton("Continue answering", onClick = { reviewMode = false })
        } else if (item.kind == "activity" && questions.isEmpty()) {
            Text("Your response", style = StudentPrompt)
            if (canEdit) {
                SntchField(
                    label = "Answer",
                    value = item.text,
                    onValueChange = { vm.saveV2Text(item.activityId, it) },
                    placeholder = "Write your response",
                    singleLine = false,
                    minLines = 6,
                )
            } else {
                Text(item.text.ifBlank { "No response saved." }, style = StudentHelp)
            }
            Text("Saved answers stay on this device until you submit.", style = StudentHelp)
        } else if (questions.isEmpty()) {
            StudentEmpty("No questions in this package", "Keep this screen open and ask your teacher to check the activity package.")
        } else {
            val question = questions[safeIndex]
            StudentSection(
                "Question ${safeIndex + 1} of ${questions.size} · " +
                    if (question.isMultipleChoice) "Multiple choice" else "Short answer",
            )
            StudentProgress(questions.size, safeIndex)
            Text(question.prompt, style = StudentPrompt)
            question.image?.let { image ->
                val bitmap = remember(image.base64) {
                    runCatching {
                        val bytes = image.bytes()
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        require(bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192) {
                            "Image dimensions exceed the supported limit."
                        }
                        var sample = 1
                        while ((bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > 4_000_000L) {
                            sample *= 2
                        }
                        val options = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
                    }.getOrNull()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = image.altText,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                } else {
                    Notice("This attached image could not be displayed. Your saved answer is unchanged.")
                }
            }
            if (question.isMultipleChoice) {
                question.options.forEachIndexed { index, option ->
                    StudentChoice(
                        text = option,
                        selected = answers[question.id.toString()] == index.toString(),
                        onClick = {
                            if (canEdit) vm.saveV2Answer(item.activityId, question.id, index.toString())
                        },
                    )
                }
            } else {
                if (canEdit) {
                    SntchField(
                        label = "Your answer",
                        value = answers[question.id.toString()].orEmpty(),
                        onValueChange = { vm.saveV2Answer(item.activityId, question.id, it) },
                        placeholder = "Type your answer",
                    )
                } else {
                    Text(answers[question.id.toString()].orEmpty().ifBlank { "No answer saved." }, style = StudentHelp)
                }
            }
            if (item.deadlineAtMs > now) {
                Text("${countdownText(((item.deadlineAtMs - now) / 1_000).toInt())} remaining", style = StudentHelp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GhostButton(
                    "Previous",
                    onClick = { questionIndex = (safeIndex - 1).coerceAtLeast(0) },
                    modifier = Modifier.weight(1f),
                    enabled = safeIndex > 0,
                )
                GhostButton(
                    "Next",
                    onClick = { questionIndex = (safeIndex + 1).coerceAtMost(questions.lastIndex) },
                    modifier = Modifier.weight(1f),
                    enabled = safeIndex < questions.lastIndex,
                )
            }
        }
        ErrorText(vm.v2Error)
        if (vm.v2Status.isNotBlank()) Notice(vm.v2Status)
        if (item.state == "hardware" || item.state == "delivered") {
            PrimaryButton(
                "Check teacher receipt",
                onClick = { vm.refreshV2Receipt(item.activityId) },
                enabled = !vm.v2Busy,
                loading = vm.v2Busy,
            )
        } else if (item.state == "confirmed") {
            StudentSection("Submission complete")
        } else {
            if (item.state == "uploading") {
                Notice("This submission is finalized locally. Retry resumes with the same saved bytes and submission ID.")
                PrimaryButton(
                    "Resume upload safely",
                    onClick = { vm.submitV2(item.activityId) },
                    enabled = !vm.v2Busy,
                    loading = vm.v2Busy,
                )
            } else if (item.state == "ready") {
                PrimaryButton(
                    "Review and finalize",
                    onClick = { reviewMode = true },
                    enabled = !beforeStart && !clockUncertain,
                )
            }
        }
        GhostButton("Save and exit safely", onClick = { confirmExit = true })
    }

    if (confirmSubmit) {
        ConfirmSheet(
            visible = true,
            title = "Finalize submission?",
            message = "You will not be able to edit these answers after finalizing. If upload is interrupted, the local record stays here.",
            confirmLabel = "Finalize and submit",
            onConfirm = {
                confirmSubmit = false
                vm.submitV2(item.activityId)
            },
            onDismiss = { confirmSubmit = false },
        )
    }
    if (confirmExit) {
        ConfirmSheet(
            visible = true,
            title = "Exit activity?",
            message = "Answers already saved on this device are kept. Exiting does not submit or delete your work.",
            confirmLabel = "Save and exit",
            onConfirm = {
                confirmExit = false
                onExit()
            },
            onDismiss = { confirmExit = false },
        )
    }
}
