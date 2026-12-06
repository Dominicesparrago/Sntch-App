package com.sntch.app.ui.teacher

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.data.LinkState
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Notice
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SectionLabel
import com.sntch.app.design.SegmentedControl
import com.sntch.app.design.SmallButton
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.TopBar
import com.sntch.app.ui.TeacherVm
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Teacher-only AI Activity Assistant.
 *
 * The approved reference exposes the composer before any provider exists. This
 * build keeps that composition but never fakes a generation: the action reports
 * that no developer gateway is configured, keeps the draft locally, and offers
 * the manual builder. Reference text is read from the chosen local file only.
 */
@Composable
fun AiAssistantScreen(vm: TeacherVm, onBack: () -> Unit, onManual: () -> Unit) {
    val link by vm.link.collectAsState()
    val context = LocalContext.current
    val saved = remember { parseAiDraft(vm.prefs.aiDraftJson) }
    var prompt by rememberSaveable { mutableStateOf(saved.prompt) }
    var reference by rememberSaveable { mutableStateOf(saved.reference) }
    var referenceName by rememberSaveable { mutableStateOf(saved.referenceName) }
    var type by rememberSaveable { mutableIntStateOf(saved.type) }
    var quantity by rememberSaveable { mutableIntStateOf(saved.quantity) }
    var difficulty by rememberSaveable { mutableIntStateOf(saved.difficulty) }
    var language by rememberSaveable { mutableIntStateOf(saved.language) }
    var points by rememberSaveable { mutableStateOf(saved.points) }
    var duration by rememberSaveable { mutableStateOf(saved.duration) }
    var allowMobile by rememberSaveable { mutableStateOf(vm.prefs.aiMobileDataAllowed) }
    var internet by remember { mutableStateOf(networkState(context)) }
    var error by remember { mutableStateOf<String?>(null) }
    var generationBlocked by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            internet = networkState(context)
            delay(4_000)
        }
    }

    fun saveDraft() {
        vm.prefs.aiDraftJson = JSONObject()
            .put("prompt", prompt)
            .put("reference", reference)
            .put("referenceName", referenceName)
            .put("type", type)
            .put("quantity", quantity)
            .put("difficulty", difficulty)
            .put("language", language)
            .put("points", points)
            .put("duration", duration)
            .toString()
    }

    DisposableEffect(Unit) { onDispose { saveDraft() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            error = null
            try {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText().take(20_000) }
                    .orEmpty()
                if (text.isBlank()) {
                    error = "That file contained no readable text. PDF and DOCX extraction is not available in this build."
                } else {
                    reference = text
                    referenceName = uri.lastPathSegment?.substringAfterLast('/') ?: "Reference text"
                }
            } catch (failure: Exception) {
                error = "That file could not be read. Attach a plain text or Markdown file."
            }
        }
    }

    val hardwareConnected = link.state == LinkState.Connected
    val internetStatus = when {
        !internet.validated -> "Unavailable"
        internet.cellular && !allowMobile -> "Mobile data off"
        internet.cellular -> "Available · mobile data"
        else -> "Available · Wi-Fi"
    }

    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar(
            "",
            onBack,
            trailing = { Text("Teacher", style = SntchType.Secondary.copy(fontWeight = FontWeight.SemiBold)) },
        )
        ScreenHeading(
            "AI Activity Assistant",
            "Drafts only. You review and approve everything before it is saved.",
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Sn.Card)
                .border(1.dp, Sn.Pale, RoundedCornerShape(12.dp)),
        ) {
            AiStatusRow(
                "SNTCH hardware",
                "Local classroom network, separate from AI",
                if (hardwareConnected) "Connected" else "Not connected",
                divider = false,
            )
            AiStatusRow(
                "Internet path",
                "Connectivity only; it does not configure the AI service",
                internetStatus,
                divider = true,
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Allow mobile data for AI", style = SntchType.RowTitle.copy(fontSize = 15.sp))
                    Text(
                        "Opt-in. Charges may apply. Classroom Wi-Fi is never changed.",
                        style = SntchType.Secondary.copy(fontSize = 12.sp),
                    )
                }
                Box(
                    Modifier.heightIn(min = 40.dp).width(64.dp)
                        .clip(CircleShape)
                        .background(if (allowMobile) Sn.Forest else Sn.Card)
                        .border(1.dp, Sn.Line, CircleShape)
                        .clickable(role = Role.Switch) {
                            allowMobile = !allowMobile
                            vm.prefs.aiMobileDataAllowed = allowMobile
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (allowMobile) "On" else "Off",
                        style = SntchType.Button.copy(
                            fontSize = 14.sp,
                            color = if (allowMobile) Sn.Card else Sn.Ink,
                        ),
                    )
                }
            }
        }
        Notice(
            "AI generation is unavailable: this build has no provisioned HTTPS gateway endpoint or " +
                "short-lived teacher session. No prompt is sent. A developer-operated gateway and " +
                "school sign-in token provider are required before generation can be enabled.",
        )

        SectionLabel("What should the activity cover?")
        SntchField(
            label = null,
            value = prompt,
            onValueChange = { prompt = it; error = null },
            placeholder = "For example: ten questions on the water cycle for Grade 6",
            singleLine = false,
            minLines = 5,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GhostButton(
                if (reference.isBlank()) "Add reference text" else "Replace reference text",
                onClick = { picker.launch(arrayOf("text/plain", "text/markdown")) },
                modifier = Modifier.weight(1f),
            )
            if (reference.isNotBlank()) {
                SmallButton("Remove", onClick = { reference = ""; referenceName = "" })
            }
        }
        if (reference.isNotBlank()) {
            Text(
                "$referenceName · ${reference.length} characters extracted on this device",
                style = SntchType.Secondary.copy(fontSize = 12.sp),
            )
        }

        SectionLabel("Question type")
        SegmentedControl(listOf("Multiple choice", "True or false", "Identification"), type, { type = it })
        SectionLabel("Questions")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SmallButton("−", onClick = { quantity = (quantity - 1).coerceAtLeast(1) })
            Text(quantity.toString(), style = SntchType.RowTitle.copy(fontSize = 20.sp))
            SmallButton("+", onClick = { quantity = (quantity + 1).coerceAtMost(30) })
        }
        SectionLabel("Difficulty")
        SegmentedControl(listOf("Easy", "Standard", "Hard"), difficulty, { difficulty = it })
        SectionLabel("Language")
        SegmentedControl(listOf("English", "Filipino", "Taglish"), language, { language = it })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            SntchField(
                "Points per question",
                points,
                { points = it.filter(Char::isDigit).take(3); error = null },
                modifier = Modifier.weight(1f),
                keyboardType = KeyboardType.Number,
            )
            SntchField(
                "Duration (minutes)",
                duration,
                { duration = it.filter(Char::isDigit).take(3); error = null },
                modifier = Modifier.weight(1f),
                keyboardType = KeyboardType.Number,
            )
        }

        if (generationBlocked || error != null) {
            Notice(
                error
                    ?: "AI generation is not available in this build. No developer gateway is configured, " +
                    "so nothing was sent and no questions were created.",
            )
        }
        ErrorText(null)
        PrimaryButton(
            "Generate draft",
            onClick = {
                saveDraft()
                error = when {
                    prompt.isBlank() -> "Describe what the activity should cover."
                    points.toIntOrNull()?.let { it in 1..100 } != true -> "Enter points between 1 and 100."
                    duration.toIntOrNull()?.let { it in 1..240 } != true -> "Enter a duration between 1 and 240 minutes."
                    else -> null
                }
                if (error == null) {
                    generationBlocked = true
                    error = "AI generation is not available in this build. No developer gateway is configured, " +
                        "so nothing was sent. Your prompt and settings are saved on this device."
                }
            },
        )
        if (generationBlocked) {
            SmallButton("Retry", onClick = {
                error = "Still no developer gateway is configured. Nothing was sent."
            })
        }
        GhostButton("Create manually instead", onClick = { saveDraft(); onManual() })
        Text(
            "The assistant never receives student records, and no student data is attached to a request. " +
                "Manual activity creation works offline.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }
}

@Composable
private fun AiStatusRow(title: String, detail: String, value: String, divider: Boolean) {
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(Sn.Pale))
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = SntchType.RowTitle.copy(fontSize = 15.sp))
            Text(detail, style = SntchType.Secondary.copy(fontSize = 12.sp))
        }
        Text(
            value,
            Modifier.width(110.dp),
            style = SntchType.Secondary.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Sn.Ink),
            textAlign = TextAlign.End,
        )
    }
}

private data class AiDraft(
    val prompt: String = "",
    val reference: String = "",
    val referenceName: String = "",
    val type: Int = 0,
    val quantity: Int = 10,
    val difficulty: Int = 1,
    val language: Int = 0,
    val points: String = "1",
    val duration: String = "15",
)

private fun parseAiDraft(raw: String): AiDraft {
    if (raw.isBlank()) return AiDraft()
    return try {
        val json = JSONObject(raw)
        AiDraft(
            prompt = json.optString("prompt"),
            reference = json.optString("reference"),
            referenceName = json.optString("referenceName"),
            type = json.optInt("type", 0).coerceIn(0, 2),
            quantity = json.optInt("quantity", 10).coerceIn(1, 30),
            difficulty = json.optInt("difficulty", 1).coerceIn(0, 2),
            language = json.optInt("language", 0).coerceIn(0, 2),
            points = json.optString("points", "1"),
            duration = json.optString("duration", "15"),
        )
    } catch (failure: Exception) {
        AiDraft()
    }
}

private data class NetworkState(val validated: Boolean, val cellular: Boolean)

private fun networkState(context: Context): NetworkState {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return NetworkState(false, false)
    val network = manager.activeNetwork ?: return NetworkState(false, false)
    val capabilities = manager.getNetworkCapabilities(network) ?: return NetworkState(false, false)
    val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    return NetworkState(
        validated = validated,
        cellular = validated && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
    )
}
