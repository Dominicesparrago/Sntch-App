package com.sntch.diagnostics.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sntch.diagnostics.camera.DiagnosticCameraPreview
import com.sntch.diagnostics.camera.CameraCapability
import com.sntch.diagnostics.core.ConsoleEntry
import com.sntch.diagnostics.core.DiagnosticMode
import com.sntch.diagnostics.core.DiagnosticRuntime
import com.sntch.diagnostics.core.DiagnosticReport
import com.sntch.diagnostics.core.DiagnosticSnapshot
import com.sntch.diagnostics.core.DiagnosticStage
import com.sntch.diagnostics.core.DiagnosticStatus
import com.sntch.diagnostics.core.DiagnosticRunner
import com.sntch.diagnostics.core.PrimaryAction
import com.sntch.diagnostics.core.ScannedQr
import com.sntch.diagnostics.core.StageResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = androidx.compose.ui.graphics.Color(0xFF162C30)
private val MutedInk = androidx.compose.ui.graphics.Color(0xFF607477)
private val TealTint = androidx.compose.ui.graphics.Color(0xFFE3F2F0)

@Composable
fun DiagnosticsScreen(
    runnerOverride: DiagnosticRunner? = null,
    requestCameraPermissionAutomatically: Boolean = true,
) {
    val context = LocalContext.current
    val runner = remember(context.applicationContext, runnerOverride) {
        runnerOverride ?: DiagnosticRuntime.create(context.applicationContext)
    }
    val snapshot by runner.snapshot.collectAsStateWithLifecycle()
    val console by runner.console.collectAsStateWithLifecycle()
    var wifiPin by remember { androidx.compose.runtime.mutableStateOf("") }
    DisposableEffect(runner) {
        onDispose { runner.cancel() }
    }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { runner.start() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TestAndCameraPanel(
            snapshot = snapshot,
            wifiPin = wifiPin,
            onWifiPinChange = { wifiPin = it },
            requestCameraPermissionAutomatically = requestCameraPermissionAutomatically,
            onModeSelected = { mode, confirmed ->
                runner.setMode(mode, qualifiedSupervisionConfirmed = confirmed)
            },
            onQr = runner::submitQr,
            modifier = Modifier.weight(0.95f),
        )

        Button(
            onClick = {
                when (snapshot.action) {
                    PrimaryAction.START -> {
                        val permissions = buildList {
                            add(android.Manifest.permission.CAMERA)
                            if (android.os.Build.VERSION.SDK_INT >= 33) {
                                add("android.permission.NEARBY_WIFI_DEVICES")
                            } else if (android.os.Build.VERSION.SDK_INT in 27..28) {
                                add(android.Manifest.permission.ACCESS_FINE_LOCATION)
                            }
                        }.filter {
                            context.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        }
                        if (permissions.isEmpty()) runner.start()
                        else permissionLauncher.launch(permissions.toTypedArray())
                    }
                    PrimaryAction.CANCEL -> {
                        wifiPin = ""
                        runner.cancel()
                    }
                    PrimaryAction.CONTINUE -> runner.continueAfterPrompt()
                    PrimaryAction.RETRY_FAILED -> {
                        if (wifiPin.matches(Regex("[A-HJ-NP-Z2-9]{8}"))) runner.setWifiPin(wifiPin)
                        wifiPin = ""
                        runner.retryFailed()
                    }
                    PrimaryAction.RESTART -> runner.restart()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(snapshot.action.label(), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        ConsolePanel(
            snapshot = snapshot,
            entries = console,
            modifier = Modifier.weight(1.05f),
        )
    }
    LaunchedEffect(snapshot.results[DiagnosticStage.WIFI]?.status) {
        if (snapshot.results[DiagnosticStage.WIFI]?.status == DiagnosticStatus.PASS) wifiPin = ""
    }
    LaunchedEffect(snapshot.mode) {
        if (snapshot.mode != DiagnosticMode.SUPERVISED_LIVE) wifiPin = ""
    }
}

@Composable
private fun TestAndCameraPanel(
    snapshot: DiagnosticSnapshot,
    wifiPin: String,
    onWifiPinChange: (String) -> Unit,
    requestCameraPermissionAutomatically: Boolean,
    onModeSelected: (DiagnosticMode, Boolean) -> Unit,
    onQr: (ScannedQr) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmLiveMode by remember { androidx.compose.runtime.mutableStateOf(false) }
    var cameraCapability by remember(snapshot.activeQrKind) {
        androidx.compose.runtime.mutableStateOf(CameraCapability())
    }
    val stage = snapshot.currentStage
    val stageResult = stage?.let(snapshot.results::get)
    var elapsedMs by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(stage, snapshot.currentStatus) {
        if (stage == null || snapshot.currentStatus != DiagnosticStatus.RUNNING) {
            elapsedMs = 0L
        } else {
            val startedAt = android.os.SystemClock.elapsedRealtime()
            while (true) {
                elapsedMs = (android.os.SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
                delay(200)
            }
        }
    }
    if (confirmLiveMode) {
        AlertDialog(
            onDismissRequest = { confirmLiveMode = false },
            title = { Text("Confirm supervised live checks") },
            text = {
                Text(
                    "A qualified adult or technician must be physically present and supervising. " +
                        "Continue only if that person is here and has agreed to supervise.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLiveMode = false
                        onModeSelected(DiagnosticMode.SUPERVISED_LIVE, true)
                    },
                ) { Text("Yes, supervision is present") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLiveMode = false }) { Text("Not now") }
            },
        )
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, androidx.compose.ui.graphics.Color(0xFFDCE7E6)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("SNTCH", color = MutedInk, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Diagnostics",
                        color = Ink,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                StatusBadge(snapshot.currentStatus)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = snapshot.mode == DiagnosticMode.SOFTWARE_FIXTURES,
                    onClick = { onModeSelected(DiagnosticMode.SOFTWARE_FIXTURES, false) },
                    label = { Text("Fixtures") },
                )
                FilterChip(
                    selected = snapshot.mode == DiagnosticMode.SUPERVISED_LIVE,
                    onClick = { confirmLiveMode = true },
                    label = { Text("Supervised live") },
                )
            }
            Text(
                if (snapshot.mode == DiagnosticMode.SOFTWARE_FIXTURES) {
                    "MODE · SOFTWARE FIXTURES · No controller communication"
                } else {
                    "MODE · SUPERVISED LIVE · Qualified technician present"
                },
                color = MutedInk,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
            )
            HorizontalDivider(color = androidx.compose.ui.graphics.Color(0xFFE5ECEB))
            if (snapshot.activeQrKind != null) {
                Text(
                    "Scan ${snapshot.activeQrKind.name.lowercase().replaceFirstChar(Char::uppercase)} QR",
                    color = Ink,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Operation: camera scan  ·  ${elapsedMs / 1000}.${(elapsedMs % 1000) / 100}s",
                    color = MutedInk,
                    fontSize = 11.sp,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Ink, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    DiagnosticCameraPreview(
                        kind = snapshot.activeQrKind,
                        onQr = onQr,
                        onCapability = { cameraCapability = it },
                        requestPermissionAutomatically = requestCameraPermissionAutomatically,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (cameraCapability.available) {
                        Surface(
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                            color = Ink.copy(alpha = 0.82f),
                            shape = RoundedCornerShape(100.dp),
                        ) {
                            val capabilities = buildList {
                                if (cameraCapability.supportsTapFocus) add("TAP FOCUS") else add("NO TAP FOCUS")
                                if (cameraCapability.automaticExposure) add("AUTO EXPOSURE") else add("NO AUTO EXPOSURE")
                                if (cameraCapability.hasFlash) add("FLASH") else add("NO FLASH")
                            }
                            Text(
                                text = capabilities.joinToString(" · ").ifBlank { "CAMERA READY" },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                color = androidx.compose.ui.graphics.Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = stage?.title ?: "Ready to check this device",
                    color = Ink,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = snapshot.failureReason ?: stageResult?.summary ?: snapshot.operation,
                    color = MutedInk,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (stage != null) {
                    Text(
                        "Operation: ${snapshot.operation}  ·  ${elapsedMs / 1000}.${(elapsedMs % 1000) / 100}s",
                        color = MutedInk,
                        fontSize = 11.sp,
                    )
                    StageProgress(stage = stage, results = snapshot.results)
                    if (stage in setOf(
                            DiagnosticStage.ACTIVITY_ACCEPTANCE,
                            DiagnosticStage.ACTIVITY_RETRIEVAL,
                            DiagnosticStage.SUBMISSION,
                        )
                    ) {
                        Surface(color = TealTint, shape = RoundedCornerShape(14.dp)) {
                            Text(
                                if (snapshot.mode == DiagnosticMode.SOFTWARE_FIXTURES) {
                                    "Activity fixture mode · no classroom records are changed."
                                } else {
                                    "Activity checks are read-only unless a supervised workflow is available."
                                },
                                modifier = Modifier.padding(12.dp),
                                color = Ink,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                    Surface(color = TealTint, shape = RoundedCornerShape(14.dp)) {
                        Text(
                            "Guided checks for permissions, connectivity, QR scans, and session flow.",
                            modifier = Modifier.padding(12.dp),
                            color = Ink,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (
                    snapshot.mode == DiagnosticMode.SUPERVISED_LIVE &&
                    (stage == DiagnosticStage.WIFI || snapshot.credentialPrompt != null)
                ) {
                    OutlinedTextField(
                        value = wifiPin,
                        onValueChange = { value ->
                            onWifiPinChange(value.uppercase().filter(Char::isLetterOrDigit).take(8))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Controller Wi-Fi PIN") },
                        supportingText = {
                            Text(snapshot.credentialPrompt ?: "Used only for Android approval; never saved or logged.")
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            }
        }
    }
}

@Composable
private fun StageProgress(
    stage: DiagnosticStage,
    results: Map<DiagnosticStage, StageResult>,
) {
    val stages = DiagnosticStage.entries
    val done = results.size.coerceAtMost(stages.size)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("CHECK ${stages.indexOf(stage) + 1} OF ${stages.size}", color = MutedInk, fontSize = 11.sp)
            Text("$done complete", color = MutedInk, fontSize = 11.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            stages.forEach { item ->
                val status = results[item]?.status
                val color = when (status) {
                    DiagnosticStatus.PASS -> MaterialTheme.colorScheme.primary
                    DiagnosticStatus.FAIL -> MaterialTheme.colorScheme.error
                    DiagnosticStatus.BLOCKED -> androidx.compose.ui.graphics.Color(0xFFE09A35)
                    else -> if (item == stage) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    else androidx.compose.ui.graphics.Color(0xFFE3EAE9)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(5.dp)
                        .background(color, RoundedCornerShape(8.dp)),
                )
            }
        }
        if (snapshotFailure(results) != null) {
            Text(snapshotFailure(results).orEmpty(), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
    }
}

private fun snapshotFailure(results: Map<DiagnosticStage, StageResult>): String? =
    results.values.firstOrNull {
        it.status == DiagnosticStatus.FAIL || it.status == DiagnosticStatus.BLOCKED
    }?.summary

@Composable
private fun StatusBadge(status: DiagnosticStatus) {
    val (label, color) = when (status) {
        DiagnosticStatus.PASS -> "PASS" to androidx.compose.ui.graphics.Color(0xFF18794E)
        DiagnosticStatus.FAIL -> "FAIL" to MaterialTheme.colorScheme.error
        DiagnosticStatus.RUNNING -> "RUNNING" to MaterialTheme.colorScheme.primary
        DiagnosticStatus.BLOCKED -> "BLOCKED" to androidx.compose.ui.graphics.Color(0xFF9A5A00)
        DiagnosticStatus.SKIPPED -> "SKIPPED" to MutedInk
        DiagnosticStatus.PENDING -> "PENDING" to MutedInk
    }
    Surface(color = color.copy(alpha = 0.1f), shape = RoundedCornerShape(100.dp)) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ConsolePanel(
    snapshot: DiagnosticSnapshot,
    entries: List<ConsoleEntry>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val lines = remember(entries) { entries.joinToString("\n", transform = ConsoleEntry::asSafeLine) }
    val scrollState = rememberScrollState()
    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) scrollState.animateScrollTo(scrollState.maxValue)
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFF112327)),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("LIVE CONSOLE", color = androidx.compose.ui.graphics.Color(0xFF9AB9B7), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("${entries.size} events", color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { clipboard.setText(AnnotatedString(lines)) },
                    enabled = entries.isNotEmpty(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = androidx.compose.ui.graphics.Color.White),
                ) {
                    Text("Copy")
                }
                TextButton(
                    onClick = {
                        val report = DiagnosticReport.export(snapshot, entries)
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                runCatching {
                                    val directory = java.io.File(context.filesDir, "diagnostics").apply { mkdirs() }
                                    java.io.File(directory, "report-${System.currentTimeMillis()}.txt")
                                        .apply { writeText(report) }
                                }.getOrNull()
                            }
                            android.widget.Toast.makeText(
                                context,
                                if (saved != null) "Sanitized report saved locally" else "Could not save report",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    enabled = entries.isNotEmpty(),
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = androidx.compose.ui.graphics.Color.White,
                    ),
                ) {
                    Text("Save")
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = androidx.compose.ui.graphics.Color(0xFF294247))
            SelectionContainer {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(scrollState)
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (entries.isEmpty()) {
                        Text(
                            "Diagnostic events will appear here.",
                            color = androidx.compose.ui.graphics.Color(0xFF9AB9B7),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    } else {
                        entries.forEach { entry ->
                            Text(
                                entry.asAnnotatedLine(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 15.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun ConsoleEntry.asAnnotatedLine(): AnnotatedString {
    val statusColor = when (status) {
        DiagnosticStatus.PASS -> Color(0xFF79D5A4)
        DiagnosticStatus.FAIL -> Color(0xFFFF8178)
        DiagnosticStatus.BLOCKED, DiagnosticStatus.SKIPPED -> Color(0xFFFFD166)
        DiagnosticStatus.RUNNING, DiagnosticStatus.PENDING -> Color(0xFF68D9E8)
    }
    return buildAnnotatedString {
        pushStyle(SpanStyle(color = Color(0xFF82999C)))
        append(timestamp)
        pop()
        append("  ")
        pushStyle(SpanStyle(color = statusColor))
        append(status.name.padEnd(7))
        append("  ")
        append(stage.name)
        append(" · ")
        append(component)
        append(" / ")
        append(operation)
        durationMs?.let { append(" · ${it}ms") }
        if (detail.isNotBlank()) {
            append("\n    ")
            append(detail)
        }
        pop()
    }
}

private fun ConsoleEntry.asSafeLine(): String = buildString {
    append(timestamp)
    append("  ")
    append(status.name.padEnd(7))
    append("  ")
    append(stage.name)
    append(" · ")
    append(component)
    append(" / ")
    append(operation)
    durationMs?.let { append(" · ${it}ms") }
    if (detail.isNotBlank()) append("\n    $detail")
}

private fun PrimaryAction.label(): String = when (this) {
    PrimaryAction.START -> "START TEST"
    PrimaryAction.CANCEL -> "CANCEL TEST"
    PrimaryAction.CONTINUE -> "CONTINUE TEST"
    PrimaryAction.RETRY_FAILED -> "RETRY FAILED TEST"
    PrimaryAction.RESTART -> "RESTART TEST"
}
