package com.sntch.app.ui.teacher

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import com.sntch.app.data.ItemEntity
import com.sntch.app.data.NewQuestion
import com.sntch.app.data.QuestionAuthoring
import com.sntch.app.data.QuestionEntity
import com.sntch.app.data.V2RunEntity
import com.sntch.app.data.authoring
import com.sntch.app.data.toNewQuestion
import com.sntch.app.data.distributionBlockers
import com.sntch.app.design.AnswerOption
import com.sntch.app.design.ConfirmSheet
import com.sntch.app.design.EmptyState
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Notice
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SectionLabel
import com.sntch.app.design.SectionTabs
import com.sntch.app.design.SegmentedControl
import com.sntch.app.design.SmallButton
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchSheet
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.Space
import com.sntch.app.design.StatusWord
import com.sntch.app.design.Tone
import com.sntch.app.design.TopBar
import com.sntch.app.ui.clockOf
import com.sntch.app.ui.statusLabel
import com.sntch.app.ui.statusTone
import com.sntch.app.ui.TeacherVm
import com.sntch.app.ui.sectionsOf
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.Base64

@Composable
fun LearningScreen(
    vm: TeacherVm,
    onItem: (String) -> Unit,
    onCreateActivity: () -> Unit,
    onCreateExam: () -> Unit,
    onAiAssistant: (() -> Unit)? = null,
    onCreateActivityWithTitle: ((String) -> Unit)? = null,
) {
    val students by vm.students.collectAsState(initial = emptyList())
    val items by vm.items.collectAsState(initial = emptyList())
    val sections = sectionsOf(students)
    LaunchedEffect(sections) {
        if (vm.section.isBlank() && sections.isNotEmpty()) vm.selectSection(sections.first())
    }
    var filter by rememberSaveable { mutableStateOf("All") }
    var query by rememberSaveable { mutableStateOf("") }
    var aiHelp by rememberSaveable { mutableStateOf(false) }
    var newActivitySheet by rememberSaveable { mutableStateOf(false) }
    var newActivityTitle by rememberSaveable { mutableStateOf("") }
    val scoped = items.filter { item ->
        (vm.section.isBlank() || item.target == vm.section) &&
            (query.isBlank() || item.title.contains(query.trim(), ignoreCase = true)) &&
            when (filter) {
                "Drafts" -> item.status == "draft"
                "Assigned" -> item.status == "active"
                "Archived" -> item.status == "completed"
                else -> true
            }
    }

    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenHeading("Activities", "Build activities, then assign them to a classroom.")
        if (sections.size > 1) {
            SectionTabs(
                sections,
                selected = sections.indexOf(vm.section).coerceAtLeast(0),
                onSelect = { vm.selectSection(sections[it]) },
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("All", "Drafts", "Assigned", "Archived").forEach { choice ->
                ReferenceFilter(choice, filter == choice) { filter = choice }
            }
        }
        SntchField(
            label = null,
            value = query,
            onValueChange = { query = it },
            placeholder = "Search activities",
            softBorder = true,
        )
        if (scoped.isEmpty()) {
            if (query.isBlank() && filter == "All") {
                EmptyState("No activities yet", "Build an activity, then assign it to a classroom.")
            } else {
                EmptyState("No matching activities", "Try a different search or filter.")
            }
        } else {
            TeacherReferenceList {
                scoped.forEachIndexed { index, item ->
                    val placement = when {
                        item.key.startsWith("local:") -> "Pending sync"
                        item.status == "completed" -> "Archived"
                        item.status == "active" -> "Assigned to ${item.target.ifBlank { "your classroom" }}"
                        else -> "Draft"
                    }
                    TeacherReferenceRow(
                        title = item.title,
                        subtitle = "${item.questionCount} question${if (item.questionCount == 1) "" else "s"} · $placement",
                        divider = index > 0,
                        onClick = { onItem(item.key) },
                    )
                }
            }
        }
        GhostButton(
            "New activity",
            onClick = {
                if (onCreateActivityWithTitle == null) {
                    onCreateActivity()
                } else {
                    newActivityTitle = ""
                    newActivitySheet = true
                }
            },
        )
        GhostButton("New examination", onClick = onCreateExam)
        PrimaryButton("Build with AI assistant", onClick = {
            if (onAiAssistant != null) onAiAssistant() else aiHelp = true
        })
    }

    SntchSheet(aiHelp, onDismiss = { aiHelp = false }) {
        Text("AI Activity Assistant", style = SntchType.SheetTitle)
        Spacer(Modifier.height(14.dp))
        Notice("AI-assisted drafting is unavailable in this build.")
        Spacer(Modifier.height(14.dp))
        GhostButton("Create manually", onClick = { aiHelp = false; onCreateActivity() })
    }

    SntchSheet(newActivitySheet, onDismiss = { newActivitySheet = false }) {
        Text("New activity", style = SntchType.SheetTitle)
        Spacer(Modifier.height(14.dp))
        SntchField(
            "Activity title",
            newActivityTitle,
            { newActivityTitle = it },
            placeholder = "",
        )
        Text("Questions and scoring are added in the editor.", style = SntchType.Secondary)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GhostButton(
                "Cancel",
                onClick = {
                    newActivitySheet = false
                    newActivityTitle = ""
                },
                modifier = Modifier.weight(1f),
            )
            PrimaryButton(
                "Create",
                onClick = {
                    val title = newActivityTitle.trim()
                    newActivitySheet = false
                    newActivityTitle = ""
                    onCreateActivityWithTitle?.invoke(title)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ReferenceFilter(label: String, selected: Boolean, onSelect: () -> Unit) {
    Box(
        Modifier.clip(CircleShape)
            .background(if (selected) Sn.Forest else Sn.Card)
            .border(1.dp, if (selected) Sn.Forest else Sn.Pale, CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 44.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = SntchType.Secondary.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) Sn.Card else Sn.Forest,
            ),
        )
    }
}

@Composable
fun CreateActivityScreen(
    vm: TeacherVm,
    onBack: () -> Unit,
    onCreated: (String) -> Unit,
    initialTitle: String = "",
) {
    var title by rememberSaveable(initialTitle) { mutableStateOf(initialTitle) }
    var instructions by remember { mutableStateOf("") }
    var publish by remember { mutableStateOf(0) }
    var localError by remember { mutableStateOf<String?>(null) }
    val questions = remember { mutableStateListOf<NewQuestion>() }
    var composerOpen by remember { mutableStateOf(false) }
    var editingQuestion by remember { mutableIntStateOf(-1) }
    var previewOpen by remember { mutableStateOf(false) }

    ScreenColumn {
        TopBar("New activity", onBack)
        Spacer(Modifier.height(6.dp))
        Text("Build an activity", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text("Create a form for ${vm.section.ifBlank { "your students" }}.", style = SntchType.Subtitle)
        Spacer(Modifier.height(12.dp))
        SntchField("Title", title, { title = it }, placeholder = "Reading check: Ecosystems")
        SntchField(
            "Instructions",
            instructions,
            { instructions = it },
            placeholder = "What should students do?",
            singleLine = false,
            minLines = 4,
        )
        SectionLabel("Questions · ${questions.size}")
        if (questions.any { it.type !in setOf("mc", "text") || it.authoring.multipleAnswers }) {
            Notice("Advanced question types are saved on this device only. Current firmware cannot receive or distribute them.")
        }
        if (questions.isEmpty()) {
            EmptyState("No questions yet", "Add multiple-choice or short-answer questions to your activity.")
        } else {
            questions.forEachIndexed { index, question ->
                ActivityQuestionDraftCard(
                    index = index,
                    question = question,
                    onEdit = { editingQuestion = index; composerOpen = true },
                    onMoveUp = { moveQuestion(questions, index, index - 1) },
                    onMoveDown = { moveQuestion(questions, index, index + 1) },
                    canMoveDown = index < questions.lastIndex,
                    onDuplicate = { questions.add(index + 1, question.copy()) },
                    onRemove = { questions.removeAt(index) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GhostButton("Add question", modifier = Modifier.weight(1f), onClick = { composerOpen = true })
            GhostButton(
                "Preview",
                modifier = Modifier.weight(1f),
                onClick = { previewOpen = true },
                enabled = questions.isNotEmpty(),
            )
        }
        SectionLabel("Save as")
        SegmentedControl(listOf("Draft", "Publish now"), publish, { publish = it })
        Spacer(Modifier.height(14.dp))
        ErrorText(localError ?: vm.error)
        PrimaryButton(
            "Create activity",
            onClick = {
                localError = when {
                    title.isBlank() -> "Enter a title."
                    instructions.isBlank() -> "Enter instructions for students."
                    questions.isEmpty() -> "Add at least one question."
                    else -> null
                }
                if (localError == null) {
                    vm.createActivity(title.trim(), instructions.trim(), questions.toList(), publish == 1) { key -> onCreated(key) }
                }
            },
            enabled = !vm.busy,
            loading = vm.busy,
        )
        Spacer(Modifier.height(12.dp))
        Notice("One accessible JPEG, PNG, or WebP image can be attached to each question. The complete package must fit the controller transfer limit.")
    }

    if (composerOpen) {
        QuestionComposer(
            initial = questions.getOrNull(editingQuestion),
            onDismiss = { composerOpen = false; editingQuestion = -1 },
            onSave = { question ->
                if (editingQuestion in questions.indices) questions[editingQuestion] = question
                else questions += question
                editingQuestion = -1
                composerOpen = false
            },
        )
    }
    if (previewOpen) {
        ActivityPreviewSheet(title, instructions, questions.toList()) { previewOpen = false }
    }
}

@Composable
private fun ActivityQuestionDraftCard(
    index: Int,
    question: NewQuestion,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    canMoveDown: Boolean,
    onDuplicate: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .questionDragReorder(index > 0, canMoveDown, onMoveUp, onMoveDown)
            .padding(bottom = 10.dp)
            .background(Sn.Card, RoundedCornerShape(com.sntch.app.design.Radius.Card))
            .border(1.dp, Sn.Line, RoundedCornerShape(com.sntch.app.design.Radius.Card))
            .padding(14.dp),
    ) {
        Text(
            questionEditorTypeLabel(question.type),
            style = SntchType.Secondary.copy(fontWeight = FontWeight.SemiBold, color = Sn.Forest),
        )
        Spacer(Modifier.height(6.dp))
        Text("${index + 1}. ${question.prompt}", style = SntchType.RowTitle)
        Spacer(Modifier.height(4.dp))
        Text(
            when (question.type) {
                "mc" -> question.options.joinToString(" · ")
                "text" -> "Accepted answers: ${question.keys.size}"
                "tf" -> "True or false"
                "enumeration" -> "${question.authoring.enumerationAnswers.size} accepted items"
                "essay" -> "${question.authoring.points} points · manual grading"
                "fill_blanks" -> "${question.authoring.blanks.size} blanks"
                "matching" -> "${question.authoring.matchingPairs.size} pairs"
                "ordering" -> "${question.authoring.orderedItems.size} ordered items"
                "image" -> if (question.imageBase64.isNotBlank()) "Image attached" else "Image-based"
                "four_pics_one_word" -> "${question.authoring.additionalImages.size} pictures · answer hidden"
                "questionnaire" -> "Unscored questionnaire"
                else -> "Question"
            },
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Edit", onClick = onEdit)
            SmallButton("Up", onClick = onMoveUp, enabled = index > 0)
            SmallButton("Down", onClick = onMoveDown, enabled = canMoveDown)
            SmallButton("Duplicate", onClick = onDuplicate)
            SmallButton("Remove", onClick = onRemove)
        }
    }
}

@Composable
private fun Modifier.questionDragReorder(
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
): Modifier {
    val density = LocalDensity.current
    val thresholdPx = with(density) { 64.dp.toPx() }
    val latestCanMoveUp = rememberUpdatedState(canMoveUp)
    val latestCanMoveDown = rememberUpdatedState(canMoveDown)
    val latestMoveUp = rememberUpdatedState(onMoveUp)
    val latestMoveDown = rememberUpdatedState(onMoveDown)
    return pointerInput(thresholdPx) {
        var accumulatedY = 0f
        detectDragGestures(
            onDragStart = { accumulatedY = 0f },
            onDragEnd = { accumulatedY = 0f },
            onDragCancel = { accumulatedY = 0f },
            onDrag = { change, dragAmount ->
                change.consume()
                accumulatedY += dragAmount.y
                if (accumulatedY >= thresholdPx && latestCanMoveDown.value) {
                    latestMoveDown.value()
                    accumulatedY -= thresholdPx
                } else if (accumulatedY <= -thresholdPx && latestCanMoveUp.value) {
                    latestMoveUp.value()
                    accumulatedY += thresholdPx
                }
            },
        )
    }
}

internal fun <T> moveQuestion(items: MutableList<T>, from: Int, to: Int) {
    if (from !in items.indices || to !in items.indices) return
    items.add(to, items.removeAt(from))
}

private fun questionEditorTypeLabel(type: String): String = when (type) {
    "mc" -> "Multiple choice"
    "text" -> "Identification"
    "tf" -> "True or false"
    "enumeration" -> "Enumeration"
    "essay" -> "Essay"
    "fill_blanks" -> "Fill in the blanks"
    "matching" -> "Matching"
    "ordering" -> "Ordering"
    "image" -> "Image-based"
    "four_pics_one_word" -> "4 Pics One Word"
    "questionnaire" -> "Questionnaire"
    else -> type
}

@Composable
private fun ActivityPreviewSheet(
    title: String,
    instructions: String,
    questions: List<NewQuestion>,
    onDismiss: () -> Unit,
) {
    SntchSheet(true, onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Student preview", style = SntchType.SheetTitle)
            Text(title.ifBlank { "Untitled activity" }, style = SntchType.PageTitle)
            if (instructions.isNotBlank()) Text(instructions, style = SntchType.Secondary)
            questions.forEachIndexed { index, question ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Sn.Card, RoundedCornerShape(com.sntch.app.design.Radius.Card))
                        .border(1.dp, Sn.Line, RoundedCornerShape(com.sntch.app.design.Radius.Card))
                        .padding(14.dp),
                ) {
                    Text("${index + 1}. ${question.prompt}", style = SntchType.RowTitle)
                    Spacer(Modifier.height(8.dp))
                    when (question.type) {
                        "mc" -> question.options.forEach { Text("○  $it", style = SntchType.Secondary) }
                        "tf" -> Text("○  True          ○  False", style = SntchType.Secondary)
                        "enumeration" -> repeat(question.authoring.enumerationAnswers.size.coerceIn(1, 5)) {
                            Text("${it + 1}. ____________________", style = SntchType.Secondary)
                        }
                        "essay" -> Text("Write your response…", style = SntchType.Secondary)
                        "fill_blanks" -> Text(
                            question.prompt.replace("___", "____________", ignoreCase = true),
                            style = SntchType.Secondary,
                        )
                        "matching" -> question.authoring.matchingPairs.forEachIndexed { i, pair ->
                            Text("${i + 1}. ${pair.left}  →  choose a match", style = SntchType.Secondary)
                        }
                        "ordering" -> question.authoring.orderedItems.forEachIndexed { i, _ ->
                            Text("☰  Item ${i + 1}", style = SntchType.Secondary)
                        }
                        "image" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                if (question.imageBase64.isBlank()) "Image attachment" else question.imageAltText,
                                style = SntchType.Secondary,
                            )
                            if (question.imageBase64.isNotBlank()) {
                                LocalQuestionImagePreview(
                                    question.imageBase64,
                                    question.imageAltText,
                                    Modifier.fillMaxWidth().height(150.dp),
                                )
                            }
                        }
                        "four_pics_one_word" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            question.authoring.additionalImages.take(4).chunked(2).forEach { rowImages ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowImages.forEach { image ->
                                        LocalQuestionImagePreview(
                                            image.base64,
                                            image.altText,
                                            Modifier.weight(1f).height(80.dp),
                                        )
                                    }
                                }
                            }
                            Text("Enter one word", style = SntchType.Secondary)
                        }
                        "questionnaire" -> Text(
                            (question.authoring.questionnaireLabels.ifEmpty { listOf("1", "2", "3", "4", "5") })
                                .joinToString("   ○  "),
                            style = SntchType.Secondary,
                        )
                        else -> Text("Short answer", style = SntchType.Secondary)
                    }
                }
            }
            Notice("Answer keys and teacher grading guides are not shown in the student preview.")
            PrimaryButton("Done", onClick = onDismiss)
        }
    }
}

@Composable
private fun LocalQuestionImagePreview(
    base64: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val image = remember(base64) {
        runCatching {
            val bytes = java.util.Base64.getDecoder().decode(base64)
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
            val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }.getOrNull()
    }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Text("Image preview unavailable", style = SntchType.Secondary)
    }
}

@Composable
fun CreateExamScreen(vm: TeacherVm, onBack: () -> Unit, onCreated: (String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("15") }
    var passing by remember { mutableStateOf("60") }
    var publish by remember { mutableStateOf(0) }
    var localError by remember { mutableStateOf<String?>(null) }
    val questions = remember { mutableStateListOf<NewQuestion>() }
    var composerOpen by remember { mutableStateOf(false) }
    var editingQuestion by remember { mutableIntStateOf(-1) }
    var previewOpen by remember { mutableStateOf(false) }

    ScreenColumn {
        TopBar("New examination", onBack)
        Spacer(Modifier.height(6.dp))
        Text("Create examination", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text("Auto-graded by the controller. One point per question.", style = SntchType.Subtitle)
        Spacer(Modifier.height(12.dp))
        SntchField("Title", title, { title = it }, placeholder = "Unit exam: Algebra")
        SntchField(
            "Instructions",
            instructions,
            { instructions = it },
            placeholder = "Read each question and choose the best answer.",
            singleLine = false,
            minLines = 3,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SntchField(
                "Duration (minutes)",
                duration,
                { duration = it.filter { char -> char.isDigit() }.take(3) },
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f),
            )
            SntchField(
                "Passing (%)",
                passing,
                { passing = it.filter { char -> char.isDigit() }.take(3) },
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f),
            )
        }
        SectionLabel("Questions")
        if (questions.any { it.type !in setOf("mc", "text") || it.authoring.multipleAnswers }) {
            Notice("Advanced question types are saved on this device only. They will not be sent to the controller or converted to text.")
        }
        if (questions.isEmpty()) {
            EmptyState("No questions yet", "Add at least one multiple-choice or identification question.")
        } else {
                questions.forEachIndexed { index, question ->
                    QuestionDraftCard(
                        index = index,
                        question = question,
                        onEdit = { editingQuestion = index; composerOpen = true },
                        onMoveUp = { moveQuestion(questions, index, index - 1) },
                        onMoveDown = { moveQuestion(questions, index, index + 1) },
                        canMoveDown = index < questions.lastIndex,
                        onDuplicate = { questions.add(index + 1, question.copy()) },
                        onRemove = { questions.removeAt(index) },
                    )
                }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GhostButton("Add question", modifier = Modifier.weight(1f), onClick = { composerOpen = true })
            GhostButton(
                "Preview",
                modifier = Modifier.weight(1f),
                onClick = { previewOpen = true },
                enabled = questions.isNotEmpty(),
            )
        }
        Spacer(Modifier.height(16.dp))
        SectionLabel("Save as")
        SegmentedControl(listOf("Draft", "Publish now"), publish, { publish = it })
        Spacer(Modifier.height(14.dp))
        ErrorText(localError ?: vm.error)
        PrimaryButton(
            "Create examination",
            onClick = {
                localError = when {
                    title.isBlank() -> "Enter a title."
                    duration.toIntOrNull() == null || duration.toInt() !in 1..240 -> "Enter a duration between 1 and 240 minutes."
                    passing.toIntOrNull() == null || passing.toInt() !in 1..100 -> "Enter a passing percentage between 1 and 100."
                    questions.isEmpty() -> "Add at least one question."
                    else -> null
                }
                if (localError == null) {
                    vm.createExam(
                        title = title.trim(),
                        instructions = instructions.trim(),
                        durationMin = duration.toInt(),
                        passingPct = passing.toInt(),
                        questions = questions.toList(),
                        publish = publish == 1,
                    ) { key -> onCreated(key) }
                }
            },
            enabled = !vm.busy,
            loading = vm.busy,
        )
        Spacer(Modifier.height(12.dp))
        Notice("One accessible JPEG, PNG, or WebP image can be attached to each question. The complete package must fit the controller transfer limit.")
    }

    if (composerOpen) {
        QuestionComposer(
            initial = questions.getOrNull(editingQuestion),
            onDismiss = { composerOpen = false; editingQuestion = -1 },
            onSave = { question ->
                if (editingQuestion in questions.indices) questions[editingQuestion] = question
                else questions += question
                editingQuestion = -1
                composerOpen = false
            },
        )
    }
    if (previewOpen) {
        ActivityPreviewSheet(title, instructions, questions.toList()) { previewOpen = false }
    }
}

@Composable
private fun QuestionDraftCard(
    index: Int,
    question: NewQuestion,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    canMoveDown: Boolean,
    onDuplicate: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .questionDragReorder(index > 0, canMoveDown, onMoveUp, onMoveDown)
            .padding(bottom = 10.dp)
            .background(Sn.Card, RoundedCornerShape(com.sntch.app.design.Radius.Card))
            .border(1.dp, Sn.Line, RoundedCornerShape(com.sntch.app.design.Radius.Card))
            .padding(14.dp),
    ) {
        Row {
            Text(
                questionEditorTypeLabel(question.type),
                style = SntchType.Secondary.copy(fontWeight = FontWeight.SemiBold, color = Sn.Forest),
            )
            Spacer(Modifier.weight(1f))
            val points = if (question.type == "essay") question.authoring.points else 1
            Text(
                if (question.type == "questionnaire") "Not scored" else "$points pt${if (points == 1) "" else "s"}",
                style = SntchType.Secondary.copy(fontSize = 12.sp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text("${index + 1}. ${question.prompt}", style = SntchType.RowTitle)
        Spacer(Modifier.height(4.dp))
        Text(
            if (question.type == "mc") {
                val correctAnswers = question.authoring.correctOptions
                    .ifEmpty { listOf(question.correct) }
                    .mapNotNull { question.options.getOrNull(it) }
                    .joinToString(", ")
                val label = if (question.authoring.multipleAnswers) "Correct answers" else "Correct"
                "$label: ${correctAnswers.ifBlank { "—" }}"
            } else if (question.type == "text") {
                "Accepted: ${question.keys.joinToString(", ")}"
            } else {
                when (question.type) {
                    "tf" -> if (question.authoring.trueFalseAnswer == true) "True is correct" else "False is correct"
                    "enumeration" -> "${question.authoring.enumerationAnswers.size} accepted items"
                    "essay" -> "${question.authoring.points} points · manual grading"
                    "fill_blanks" -> "${question.authoring.blanks.size} blank answer(s) saved"
                    "matching" -> "${question.authoring.matchingPairs.size} answer pairs saved"
                    "ordering" -> "${question.authoring.orderedItems.size} ordered items saved"
                    "image" -> if (question.imageBase64.isNotBlank()) "Accessible image attached" else "Image not attached"
                    "four_pics_one_word" -> "${question.authoring.additionalImages.size} pictures · answer saved"
                    "questionnaire" -> "Unscored · responses collected"
                    else -> "Saved locally"
                }
            },
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Edit", onClick = onEdit)
            SmallButton("Up", onClick = onMoveUp, enabled = index > 0)
            SmallButton("Down", onClick = onMoveDown, enabled = canMoveDown)
            SmallButton("Duplicate", onClick = onDuplicate)
            SmallButton("Remove", onClick = onRemove)
        }
    }
}

@Composable
private fun QuestionComposer(
    initial: NewQuestion? = null,
    onDismiss: () -> Unit,
    onSave: (NewQuestion) -> Unit,
) {
    val questionTypes = listOf(
        "mc" to "Multiple choice",
        "tf" to "True or false",
        "text" to "Identification",
        "enumeration" to "Enumeration",
        "essay" to "Essay",
        "fill_blanks" to "Fill in the blanks",
        "matching" to "Matching",
        "ordering" to "Ordering",
        "image" to "Image-based",
        "four_pics_one_word" to "4 Pics One Word",
        "questionnaire" to "Questionnaire",
    )
    var type by remember(initial) { mutableStateOf(initial?.type ?: "mc") }
    var prompt by remember(initial) { mutableStateOf(initial?.prompt.orEmpty()) }
    var options by remember(initial) {
        mutableStateOf(
            if (initial?.type == "mc") initial.options + List((4 - initial.options.size).coerceAtLeast(0)) { "" }
            else listOf("", "", "", ""),
        )
    }
    var correct by remember(initial) { mutableIntStateOf(initial?.correct ?: 0) }
    var imageBase64 by remember(initial) { mutableStateOf(initial?.imageBase64.orEmpty()) }
    var imageMimeType by remember(initial) { mutableStateOf(initial?.imageMimeType.orEmpty()) }
    var imageAltText by remember(initial) { mutableStateOf(initial?.imageAltText.orEmpty()) }
    val authoring = initial?.authoring ?: QuestionAuthoring()
    var multipleAnswers by remember(initial) { mutableStateOf(authoring.multipleAnswers) }
    var correctOptions by remember(initial) {
        mutableStateOf(authoring.correctOptions.ifEmpty { listOf(initial?.correct ?: 0) })
    }
    var trueFalseAnswer by remember(initial) { mutableStateOf(authoring.trueFalseAnswer ?: true) }
    var answerText by remember(initial) {
        mutableStateOf(
            when (initial?.type) {
                "text" -> initial?.keys?.joinToString("\n") ?: authoring.acceptedAnswers.joinToString("\n")
                "enumeration" -> authoring.enumerationAnswers.joinToString("\n")
                "fill_blanks" -> authoring.blanks.joinToString("\n")
                else -> initial?.keys?.joinToString("\n") ?: authoring.acceptedAnswers.joinToString("\n")
            },
        )
    }
    var gradingGuide by remember(initial) { mutableStateOf(authoring.gradingGuide) }
    var points by remember(initial) { mutableStateOf(authoring.points.toString()) }
    var matchingText by remember(initial) {
        mutableStateOf(authoring.matchingPairs.joinToString("\n") { "${it.left} | ${it.right}" })
    }
    var orderedText by remember(initial) { mutableStateOf(authoring.orderedItems.joinToString("\n")) }
    var answerWord by remember(initial) { mutableStateOf(authoring.answerWord) }
    var scaleText by remember(initial) { mutableStateOf(authoring.questionnaireLabels.joinToString("\n")) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var additionalImages by remember(initial) { mutableStateOf(authoring.additionalImages) }
    var pictureAltText by remember(initial) {
        mutableStateOf(authoring.additionalImages.joinToString("\n") { it.altText })
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                require(mime in setOf("image/jpeg", "image/png", "image/webp")) {
                    "Choose a JPEG, PNG, or WebP image."
                }
                val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 128 * 1024) { "Choose an image no larger than 128 KiB." }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: error("The selected image could not be opened.")
                val image = com.sntch.app.data.PackagedImage(
                    mimeType = mime,
                    altText = imageAltText.ifBlank { "Attached question image" },
                    base64 = Base64.getEncoder().encodeToString(bytes),
                )
                com.sntch.app.data.ActivityPackage(
                    activityId = "validation",
                    title = "",
                    instructions = "",
                    kind = "activity",
                    durationMin = 0,
                    rulesVersion = 1,
                    questions = listOf(
                        com.sntch.app.data.PackagedQuestion(1, "text", "x", image = image),
                    ),
                ).encode()
                imageBase64 = image.base64
                imageMimeType = image.mimeType
                error = null
            }.onFailure { error = it.message ?: "This image could not be attached." }
        }
    }
    val fourPicturesPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        runCatching {
            require(uris.size <= 4) { "Choose no more than four pictures." }
            val descriptions = pictureAltText.lines()
            additionalImages = uris.mapIndexed { index, uri ->
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                require(mime in setOf("image/jpeg", "image/png", "image/webp")) {
                    "Choose JPEG, PNG, or WebP pictures."
                }
                val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 128 * 1024) { "Each picture must be no larger than 128 KiB." }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: error("A selected picture could not be opened.")
                val description = descriptions.getOrNull(index)?.trim().orEmpty()
                require(description.isNotBlank()) { "Add one image description per selected picture, then choose the pictures again." }
                require(description.length <= 240) { "Each picture description must be 240 characters or fewer." }
                com.sntch.app.data.LocalQuestionImage(
                    mimeType = mime,
                    altText = description,
                    base64 = Base64.getEncoder().encodeToString(bytes),
                )
            }
            pictureAltText = additionalImages.joinToString("\n") { it.altText }
            error = null
        }.onFailure { error = it.message ?: "These pictures could not be attached." }
    }

    fun saveQuestion() {
        val filled = options.mapIndexedNotNull { index, option ->
            option.trim().takeIf(String::isNotEmpty)?.let { index to it }
        }
        val answerIndex = filled.indexOfFirst { it.first == correct }
        val selectedCorrectIndices = filled.mapIndexedNotNull { newIndex, (sourceIndex, _) ->
            newIndex.takeIf { sourceIndex in correctOptions }
        }
        val accepted = answerText.lines().map(String::trim).filter(String::isNotEmpty)
        error = when {
            prompt.isBlank() -> "Enter the question."
            type == "mc" && filled.size < 2 -> "Add at least two options."
            type == "mc" && correctOptions.none { selected -> filled.any { it.first == selected } } ->
                "Choose at least one filled correct option."
            type == "text" && accepted.isEmpty() -> "Add at least one accepted answer."
            type == "enumeration" && answerText.lines().none(String::isNotBlank) -> "Add at least one accepted item."
            type == "enumeration" && answerText.lines().count(String::isNotBlank) > 5 -> "Enumeration supports up to five accepted items."
            type == "essay" && (points.toIntOrNull() == null || points.toInt() !in 1..100) -> "Enter points from 1 to 100."
            type == "fill_blanks" && answerText.lines().none(String::isNotBlank) -> "Add an accepted answer for each blank."
            type == "fill_blanks" && prompt.split("___", ignoreCase = true).size - 1 != answerText.lines().count(String::isNotBlank) ->
                "Add one accepted-answer line for each ___ in the prompt."
            type == "matching" && matchingText.lines().none {
                val pair = it.split("|", limit = 2)
                pair.size == 2 && pair[0].isNotBlank() && pair[1].isNotBlank()
            } -> "Add at least one complete left | right pair."
            type == "ordering" && orderedText.lines().count(String::isNotBlank) < 2 -> "Add at least two ordered items."
            type == "four_pics_one_word" && answerWord.isBlank() -> "Enter the accepted word."
            type == "four_pics_one_word" && additionalImages.size != 4 -> "Choose exactly four pictures."
            type == "four_pics_one_word" && pictureAltText.lines().count(String::isNotBlank) != 4 ->
                "Add one image description for each of the four pictures."
            type == "four_pics_one_word" && pictureAltText.lines().any { it.trim().length > 240 } ->
                "Each picture description must be 240 characters or fewer."
            type == "image" && imageBase64.isBlank() -> "Attach an image."
            imageBase64.isNotBlank() && imageAltText.isBlank() ->
                "Describe the image for students who use assistive technology."
            imageBase64.isNotBlank() && imageAltText.length > 240 ->
                "Image description must be 240 characters or fewer."
            else -> null
        }
        if (error != null) return
        onSave(
            NewQuestion(
                type = type,
                prompt = prompt.trim(),
                options = if (type == "mc") filled.map { it.second } else emptyList(),
                correct = if (type == "mc") selectedCorrectIndices.firstOrNull() ?: answerIndex else 0,
                keys = if (type == "text") accepted else emptyList(),
                imageBase64 = imageBase64,
                imageMimeType = imageMimeType,
                imageAltText = imageAltText.trim(),
                authoring = QuestionAuthoring(
                    multipleAnswers = type == "mc" && multipleAnswers,
                    correctOptions = if (type == "mc") selectedCorrectIndices else emptyList(),
                    trueFalseAnswer = if (type == "tf") trueFalseAnswer else null,
                    acceptedAnswers = if (type == "text") accepted else emptyList(),
                    enumerationAnswers = if (type == "enumeration") answerText.lines().map(String::trim).filter(String::isNotEmpty) else emptyList(),
                    gradingGuide = gradingGuide.trim(),
                    points = points.toIntOrNull()?.coerceIn(1, 100) ?: 1,
                    blanks = if (type == "fill_blanks") answerText.lines().map(String::trim).filter(String::isNotEmpty) else emptyList(),
                    matchingPairs = if (type == "matching") matchingText.lines().mapNotNull { line ->
                        val split = line.split("|", limit = 2)
                        if (split.size == 2 && split[0].isNotBlank() && split[1].isNotBlank()) {
                            com.sntch.app.data.MatchingPair(split[0].trim(), split[1].trim())
                        } else null
                    } else emptyList(),
                    orderedItems = if (type == "ordering") orderedText.lines().map(String::trim).filter(String::isNotEmpty) else emptyList(),
                    additionalImages = if (type == "four_pics_one_word") {
                        val descriptions = pictureAltText.lines().map(String::trim).filter(String::isNotEmpty)
                        additionalImages.mapIndexed { index, image ->
                            image.copy(altText = descriptions.getOrElse(index) { image.altText })
                        }
                    } else authoring.additionalImages,
                    answerWord = if (type == "four_pics_one_word") answerWord.trim() else "",
                    questionnaireLabels = if (type == "questionnaire") scaleText.lines().map(String::trim).filter(String::isNotEmpty) else emptyList(),
                ),
            ),
        )
    }

    SntchSheet(true, onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (initial == null) "Add question" else "Edit question", style = SntchType.SheetTitle)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Question type", style = SntchType.FieldLabel)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    questionTypes.forEach { (key, label) ->
                        ReferenceFilter(label, type == key) { type = key }
                    }
                }
            }
            SntchField(
                "Question", prompt, { prompt = it },
                placeholder = "Enter the question",
                singleLine = false,
                minLines = 2,
            )
            if (imageBase64.isBlank()) {
                GhostButton("Attach image", onClick = { imagePicker.launch("image/*") })
            } else {
                Text("Image attached · $imageMimeType", style = SntchType.Secondary)
                SntchField(
                    "Image description",
                    imageAltText,
                    { imageAltText = it.take(300) },
                    placeholder = "Describe the image",
                    singleLine = false,
                    minLines = 2,
                )
                GhostButton("Replace image", onClick = { imagePicker.launch("image/*") })
                GhostButton("Remove image", onClick = {
                    imageBase64 = ""
                    imageMimeType = ""
                    imageAltText = ""
                })
            }
            when (type) {
                "mc" -> {
                options.forEachIndexed { index, option ->
                    SntchField(
                        label = "Option ${index + 1}",
                        value = option,
                        onValueChange = { value -> options = options.toMutableList().also { it[index] = value } },
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (multipleAnswers) "Correct options" else "Correct option", style = SntchType.FieldLabel)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEachIndexed { index, option ->
                            if (option.isNotBlank()) ReferenceFilter(
                                ('A'.code + index).toChar().toString(),
                                index in correctOptions,
                            ) {
                                correct = index
                                correctOptions = if (multipleAnswers) {
                                    if (index in correctOptions) correctOptions - index else correctOptions + index
                                } else listOf(index)
                            }
                        }
                    }
                }
                ReferenceFilter("Allow multiple answers", multipleAnswers) {
                    multipleAnswers = !multipleAnswers
                    correctOptions = correctOptions.take(1)
                }
                }
                "text" -> SntchField(
                    "Accepted answers", answerText, { answerText = it },
                    placeholder = "One accepted answer per line",
                    helper = "Use one accepted spelling or answer per line.",
                )
                "tf" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReferenceFilter("True", trueFalseAnswer) { trueFalseAnswer = true }
                    ReferenceFilter("False", !trueFalseAnswer) { trueFalseAnswer = false }
                }
                "enumeration" -> SntchField(
                    "Accepted items", answerText, { answerText = it }, placeholder = "One accepted answer per line",
                    helper = "Students provide items from this list.",
                )
                "essay" -> {
                    SntchField("Points", points, { points = it.filter(Char::isDigit).take(3) }, keyboardType = KeyboardType.Number)
                    SntchField("Grading guide", gradingGuide, { gradingGuide = it }, placeholder = "Optional rubric shown only to you", singleLine = false, minLines = 3)
                }
                "fill_blanks" -> SntchField(
                    "Accepted answer per blank", answerText, { answerText = it },
                    placeholder = "Write the answer for each ___, one per line",
                    helper = "Use ___ in the prompt. Add accepted alternatives on the same line separated by commas.",
                    singleLine = false, minLines = 3,
                )
                "matching" -> SntchField(
                    "Matching pairs", matchingText, { matchingText = it }, placeholder = "Term | definition",
                    helper = "One pair per line.", singleLine = false, minLines = 4,
                )
                "ordering" -> SntchField(
                    "Correct order", orderedText, { orderedText = it }, placeholder = "One item per line",
                    helper = "Students see these items shuffled.", singleLine = false, minLines = 4,
                )
                "image" -> Text("Attach one accessible image above. The image remains a bounded local attachment.", style = SntchType.Secondary)
                "four_pics_one_word" -> {
                    SntchField(
                        "Picture descriptions",
                        pictureAltText,
                        { pictureAltText = it.take(4 * 241) },
                        placeholder = "One accessible description per line",
                        helper = "Choose up to four JPEG, PNG, or WebP images. Each image is limited to 128 KiB.",
                        singleLine = false,
                        minLines = 3,
                    )
                    GhostButton("Choose pictures", onClick = { fourPicturesPicker.launch("image/*") })
                    Text("${additionalImages.size} picture(s) selected", style = SntchType.Secondary)
                    SntchField("Accepted word", answerWord, { answerWord = it }, placeholder = "Word")
                }
                "questionnaire" -> SntchField(
                    "Scale labels", scaleText, { scaleText = it }, placeholder = "One label per scale value",
                    helper = "Responses are collected, not scored.", singleLine = false, minLines = 3,
                )
            }
            ErrorText(error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("Cancel", modifier = Modifier.weight(1f), onClick = onDismiss)
                PrimaryButton(if (initial == null) "Add question" else "Save question", modifier = Modifier.weight(1f), onClick = ::saveQuestion)
            }
        }
    }
}

@Composable
fun ItemDetailScreen(
    vm: TeacherVm,
    itemKey: String,
    onBack: () -> Unit,
    onQuestions: (String) -> Unit,
    onSubmissions: (String) -> Unit,
    onPreview: (String) -> Unit,
    onHardware: () -> Unit,
) {
    val items by vm.items.collectAsState(initial = emptyList())
    val item = items.firstOrNull { it.key == itemKey }
    val questions by vm.repo.questions(itemKey).collectAsState(initial = emptyList())
    val runs by vm.v2Runs.collectAsState(initial = emptyList())
    val run = runs.firstOrNull { it.itemKey == itemKey }
    var confirmArchive by remember { mutableStateOf(false) }
    var startDelay by rememberSaveable(itemKey) { mutableStateOf("2") }
    var durationMin by rememberSaveable(itemKey) { mutableStateOf("30") }

    ScreenColumn {
        TopBar(if (item?.kind == "exam") "Examination" else "Activity", onBack)
        if (item == null) {
            EmptyState("Item not available", "The controller no longer lists this item. Refresh Learning.")
            return@ScreenColumn
        }
        Spacer(Modifier.height(6.dp))
        Text(item.title, style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text(
            "${item.target.ifBlank { "All sections" }} section · " +
                if (item.kind == "exam") {
                    "${item.durationMin} min · ${item.questionCount} questions"
                } else if (item.questionCount > 0) {
                    "${item.questionCount} questions"
                } else {
                    "written response"
                },
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(12.dp))
        StatusWord(
            if (item.key.startsWith("local:")) "Pending sync" else statusLabel(item.status),
            if (item.key.startsWith("local:")) Tone.Warn else statusTone(item.status),
        )
        Spacer(Modifier.height(14.dp))
        if (item.instructions.isNotBlank()) {
            Text(item.instructions, style = SntchType.Secondary)
            Spacer(Modifier.height(14.dp))
        }
        if (item.key.startsWith("local:")) {
            Notice("This item is in the outbox. The controller assigns its id when the pending write syncs. Classroom distribution below uses HTTPS v2 and does not wait for that legacy id.")
            Spacer(Modifier.height(12.dp))
        }
        ClassroomDistributionCard(
            vm = vm,
            item = item,
            questions = questions,
            run = run,
            startDelay = startDelay,
            onStartDelay = { startDelay = it },
            durationMin = durationMin,
            onDuration = { durationMin = it },
            onHardware = onHardware,
        )
        Spacer(Modifier.height(14.dp))
        if (item.status == "draft" && item.remoteId > 0) {
            PrimaryButton("Publish now", onClick = { vm.publish(item) }, enabled = !vm.busy)
            Spacer(Modifier.height(10.dp))
        }
        if (item.status != "draft") {
            PrimaryButton(
                "Review submissions",
                onClick = { onSubmissions(item.key) },
                enabled = item.remoteId > 0,
            )
            Spacer(Modifier.height(10.dp))
        } else {
            GhostButton("Review submissions", onClick = { onSubmissions(item.key) }, enabled = item.remoteId > 0)
            Spacer(Modifier.height(10.dp))
        }
        if (item.kind == "exam" || questions.isNotEmpty()) {
            GhostButton("Questions", onClick = { onQuestions(item.key) })
            Spacer(Modifier.height(10.dp))
            GhostButton("Preview as student", onClick = { onPreview(item.key) })
            Spacer(Modifier.height(10.dp))
        }
        if (item.status != "completed" && item.remoteId > 0) {
            GhostButton("Archive item", onClick = { confirmArchive = true })
            Spacer(Modifier.height(10.dp))
        }
        Notice("Editing or duplicating an item after creation is not supported by this controller firmware. Create a new item instead.")
    }

    ConfirmSheet(
        visible = confirmArchive,
        title = "Archive item",
        message = "The controller marks the item completed, so it leaves active lists. Submitted answers are kept. This firmware has no separate archive step.",
        confirmLabel = "Archive",
        onConfirm = {
            confirmArchive = false
            item?.let { vm.archive(it) }
        },
        onDismiss = { confirmArchive = false },
    )
}

@Composable
private fun ClassroomDistributionCard(
    vm: TeacherVm,
    item: ItemEntity,
    questions: List<QuestionEntity>,
    run: V2RunEntity?,
    startDelay: String,
    onStartDelay: (String) -> Unit,
    durationMin: String,
    onDuration: (String) -> Unit,
    onHardware: () -> Unit,
) {
    SectionLabel("Classroom distribution")
    if (!vm.v2TeacherPaired) {
        Notice("Pair with the classroom hardware once. Distribution, readiness and receipts then stay on this screen.")
        GhostButton("Open classroom hardware", onClick = onHardware)
        return
    }
    if (run == null) {
        val delay = startDelay.toIntOrNull()
        val duration = durationMin.toIntOrNull()
        val unsupportedTypes = distributionBlockers(questions)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SntchField(
                "Starts in (minutes)",
                startDelay,
                { onStartDelay(it.filter(Char::isDigit).take(4)) },
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f),
            )
            SntchField(
                "Answering time (minutes)",
                durationMin,
                { onDuration(it.filter(Char::isDigit).take(4)) },
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f),
            )
        }
        Notice(
            if (unsupportedTypes.isNotEmpty()) {
                "Distribution is unavailable: this firmware supports multiple-choice and short-text questions only. " +
                    "Unsupported question types remain saved on this device and will not be converted."
            } else if (item.kind == "exam" && questions.isEmpty()) {
                "Add at least one question before assigning this examination."
            } else {
                "Students download the package, answer offline and upload a receipt. Answer keys never leave this device."
            },
        )
        vm.v2Error?.let { ErrorText(it) }
        PrimaryButton(
            "Assign to classroom",
            onClick = {
                val start = System.currentTimeMillis() + (delay ?: 0) * 60_000L
                val deadline = start + (duration ?: 0) * 60_000L
                vm.distribute(item, questions, start, deadline)
            },
            enabled = !vm.v2Busy && delay != null && duration != null && duration > 0 &&
                !(item.kind == "exam" && questions.isEmpty()) && unsupportedTypes.isEmpty(),
            loading = vm.v2Busy,
        )
        if (vm.v2Busy && vm.v2Status.isNotBlank()) Text(vm.v2Status, style = SntchType.Secondary)
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Notice(
            "Published to the controller from ${clockOf(run.createdAtMs)}. " +
                "${run.activityBytes} bytes verified, CRC ${run.activityCrc32.uppercase()}. " +
                "The package contains no answer key; students still need classroom admission.",
        )
        val state = vm.v2RunState
        val controllerState = state?.takeIf { it.runId == run.runId }
        val isComplete = controllerState?.complete == true || run.state == "complete"
        val phaseLabel = when (controllerState?.phase) {
            "distribution" -> "Scheduled · distribution window"
            "answering" -> "Answering"
            "submission" -> "Submission collection"
            "complete" -> "Run complete"
            "none", null, "" -> "Scheduled"
            else -> controllerState?.phase?.replaceFirstChar(Char::uppercase) ?: "Scheduled"
        }
        if (isComplete) {
            StatusWord("Run complete", Tone.Forest)
        } else {
            StatusWord(phaseLabel, Tone.Warn)
        }
        if (controllerState != null) {
            Text(
                "${controllerState.ready} student${if (controllerState.ready == 1) "" else "s"} ready · " +
                    "${controllerState.rulesVersion} rules · controller revision ${controllerState.revision}",
                style = SntchType.Secondary,
            )
        } else {
            Text(
                "Run ${if (isComplete) "completed" else "scheduled"} · ${run.rulesVersion} rules. " +
                    "Refresh to read the controller's current TFT status.",
                style = SntchType.Secondary,
            )
        }
        vm.v2Error?.let { ErrorText(it) }
        if (vm.v2Busy && vm.v2Status.isNotBlank()) Text(vm.v2Status, style = SntchType.Secondary)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Refresh controller status", onClick = { vm.refreshV2Run() }, enabled = !vm.v2Busy)
            GhostButton("Collect verified submissions", onClick = { vm.collectV2Submissions(run) }, enabled = !vm.v2Busy)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(
                "Serve queued activity requests",
                onClick = { vm.serveV2ActivityRequests(run) },
                enabled = !vm.v2Busy,
            )
            GhostButton(
                "Collect relay submissions",
                onClick = { vm.collectV2RelaySubmissions(run) },
                enabled = !vm.v2Busy,
            )
        }
        GhostButton(
            "Recover archived submissions",
            onClick = { vm.collectV2ArchivedSubmissions() },
            enabled = !vm.v2Busy,
        )
        if (!isComplete) {
            GhostButton("Complete run on controller", onClick = { vm.completeV2Run(run) }, enabled = !vm.v2Busy)
        }
        Notice(
            "Schedule/configure, activity delivery, submission collection and completion use the paired teacher's " +
                "authenticated HTTPS v2 routes. Completion closes this run and keeps collected records; run revocation " +
                "is not a supported controller action. Student admission/revocation remains a separate classroom control.",
        )
        Notice("Results release uses the existing classroom results path; HTTPS v2 exposes no results route, so a score is not written to the controller package.")
    }
}

@Composable
fun QuestionEditorScreen(vm: TeacherVm, itemKey: String, onBack: () -> Unit, onPreview: () -> Unit) {
    val items by vm.items.collectAsState(initial = emptyList())
    val questions by vm.repo.questions(itemKey).collectAsState(initial = emptyList())
    val item = items.firstOrNull { it.key == itemKey }
    var expanded by rememberSaveable(itemKey) { mutableStateOf<Int?>(null) }
    var editingQuestion by remember(itemKey) { mutableIntStateOf(-1) }
    var composerOpen by remember(itemKey) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val locallyEditable = itemKey.startsWith("local:")

    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar("Activities", onBack)
        Text(item?.title ?: "Questions", style = SntchType.PageTitle)
        Text("${questions.size} saved question${if (questions.size == 1) "" else "s"}", style = SntchType.Secondary)
        if (questions.isEmpty()) {
            EmptyState("No questions yet", if (locallyEditable) "Add a question to this local activity." else "This item has no questions on the controller.")
        }
        if (locallyEditable) {
            questions.forEachIndexed { index, question ->
                ActivityQuestionDraftCard(
                    index = index,
                    question = question.toNewQuestion(),
                    onEdit = { editingQuestion = index; composerOpen = true },
                    onMoveUp = {
                        val drafts = questions.map { it.toNewQuestion() }.toMutableList()
                        moveQuestion(drafts, index, index - 1)
                        scope.launch { vm.repo.saveLocalQuestions(itemKey, drafts) }
                    },
                    onMoveDown = {
                        val drafts = questions.map { it.toNewQuestion() }.toMutableList()
                        moveQuestion(drafts, index, index + 1)
                        scope.launch { vm.repo.saveLocalQuestions(itemKey, drafts) }
                    },
                    canMoveDown = index < questions.lastIndex,
                    onDuplicate = {},
                    onRemove = {
                        val remaining = questions.map { it.toNewQuestion() }.toMutableList().also { it.removeAt(index) }
                        scope.launch { vm.repo.saveLocalQuestions(itemKey, remaining) }
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GhostButton("Add question", onClick = { editingQuestion = -1; composerOpen = true })
                GhostButton("Student preview", onClick = onPreview, enabled = questions.isNotEmpty())
            }
            Notice("Changes are stored only on this device. Unsupported question types cannot be sent to current classroom firmware.")
        } else {
            TeacherReferenceList {
                questions.forEachIndexed { index, question ->
                    val open = expanded == index
                    TeacherReferenceRow(
                        "${index + 1}. ${question.prompt}",
                        "${questionTypeLabel(question)} · ${if (question.type == "essay") "${question.authoring().points} pts · manual grading" else "locally authored"}",
                        divider = index > 0,
                        onClick = { expanded = if (open) null else index },
                        end = { Text(if (open) "−" else "+", style = SntchType.RowTitle) },
                    )
                    if (open) {
                        val options = stringsOf(question.options)
                        val shownAnswers = if (question.type == "mc") {
                            listOfNotNull(options.getOrNull(question.correct))
                        } else {
                            stringsOf(question.keys)
                        }
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                            Text(
                                if (shownAnswers.isEmpty()) "Answer key unavailable" else "Accepted: ${shownAnswers.joinToString(", ")}",
                                style = SntchType.Secondary,
                            )
                        }
                    }
                }
            }
            GhostButton("Preview", onClick = onPreview, enabled = questions.isNotEmpty())
            Notice("The controller stores these questions as read-only. To make changes, create a new examination.")
        }
    }
    if (composerOpen && locallyEditable) {
        QuestionComposer(
            initial = questions.getOrNull(editingQuestion)?.toNewQuestion(),
            onDismiss = { composerOpen = false; editingQuestion = -1 },
            onSave = { updated ->
                val drafts = questions.map { it.toNewQuestion() }.toMutableList()
                if (editingQuestion in drafts.indices) drafts[editingQuestion] = updated else drafts += updated
                scope.launch { vm.repo.saveLocalQuestions(itemKey, drafts) }
                composerOpen = false
                editingQuestion = -1
            },
        )
    }
}

@Composable
fun PreviewQuestionsScreen(vm: TeacherVm, itemKey: String, onBack: () -> Unit) {
    val questions by vm.repo.questions(itemKey).collectAsState(initial = emptyList())

    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar("Editor", onBack)
        ScreenHeading("Student view", "Read-only. Answer keys are hidden.")
        if (questions.isEmpty()) {
            EmptyState("Nothing to preview", "Add questions first.")
        }
        questions.forEachIndexed { index, question ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Question ${index + 1} of ${questions.size} · ${questionTypeLabel(question)}", style = SntchType.Secondary)
                Text(question.prompt, style = SntchType.SheetTitle)
                val details = question.authoring()
                when (question.type) {
                    "mc" -> stringsOf(question.options).forEach { option ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Sn.Card)
                                .border(1.dp, Sn.Pale, RoundedCornerShape(10.dp))
                                .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(18.dp).border(1.dp, Sn.Forest, CircleShape))
                            Text(option, style = SntchType.RowTitle)
                        }
                    }
                    "tf" -> Text("○  True               ○  False", style = SntchType.RowTitle)
                    "enumeration" -> repeat(details.enumerationAnswers.size.coerceIn(1, 5)) {
                        Text("${it + 1}. ____________________", style = SntchType.RowTitle)
                    }
                    "fill_blanks" -> Text(
                        question.prompt.replace("___", "____________", ignoreCase = true),
                        style = SntchType.RowTitle,
                    )
                    "matching" -> details.matchingPairs.forEachIndexed { i, pair ->
                        Text("${i + 1}. ${pair.left}  →  choose a match", style = SntchType.RowTitle)
                    }
                    "ordering" -> details.orderedItems.indices.forEach {
                        Text("☰  Item ${it + 1}", style = SntchType.RowTitle)
                    }
                    "image" -> Text(
                        if (question.imageBase64.isNotBlank()) "Image · ${question.imageAltText}" else "Image attachment",
                        style = SntchType.RowTitle,
                    )
                    "four_pics_one_word" -> Text(
                        "▦  ${details.additionalImages.size} pictures · Enter one word",
                        style = SntchType.RowTitle,
                    )
                    "questionnaire" -> Text(
                        (details.questionnaireLabels.ifEmpty { listOf("1", "2", "3", "4", "5") }).joinToString("   ○  "),
                        style = SntchType.RowTitle,
                    )
                    else -> Text(
                        "Type your answer",
                        style = SntchType.Secondary,
                        modifier = Modifier.fillMaxWidth()
                            .background(Sn.Card, RoundedCornerShape(8.dp))
                            .border(1.dp, Sn.Border, RoundedCornerShape(8.dp))
                            .padding(14.dp),
                    )
                }
            }
        }
    }
}

private fun questionTypeLabel(question: QuestionEntity): String =
    questionEditorTypeLabel(question.type)

private fun stringsOf(json: String): List<String> = try {
    val array = JSONArray(json)
    (0 until array.length()).map { array.optString(it) }
} catch (error: Exception) {
    emptyList()
}
