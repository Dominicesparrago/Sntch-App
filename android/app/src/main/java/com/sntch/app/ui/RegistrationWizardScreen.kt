package com.sntch.app.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.LocalReduceMotion
import com.sntch.app.design.SntchSheet
import com.sntch.app.design.initialsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Form state for one local teacher or student profile. Credentials are never persisted here. */
data class ProfileRegistrationDraft(
    val fullName: String = "",
    /** Retained to restore older saved drafts; age is not collected by the final registration flow. */
    val age: String = "",
    val teacherId: String = "",
    val studentNumber: String = "",
    val schoolEmail: String = "",
    val school: String = "",
    val department: String = "",
    val program: String = "",
    val yearLevel: String = "",
    val section: String = "",
    val passcode: String = "",
    val confirmPasscode: String = "",
    val acceptedTerms: Boolean = false,
    val photoUri: String? = null,
) {
}

@Composable
fun RegistrationWizardScreen(
    studentMode: Boolean,
    draft: ProfileRegistrationDraft,
    onDraftChange: (ProfileRegistrationDraft) -> Unit,
    error: String?,
    busy: Boolean,
    onCreate: () -> Unit,
    onBack: () -> Unit,
    initialStep: Int = 0,
) {
    var step by rememberSaveable { mutableStateOf(initialStep.coerceIn(0, 3)) }
    var stepError by remember { mutableStateOf<String?>(null) }
    var showTerms by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var photoBitmap by remember(draft.photoUri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onDraftChange(draft.copy(photoUri = uri.toString()))
    }
    LaunchedEffect(draft.photoUri) {
        val raw = draft.photoUri ?: return@LaunchedEffect
        photoBitmap = withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply { inSampleSize = 4 }
                context.contentResolver.openInputStream(Uri.parse(raw))?.use { BitmapFactory.decodeStream(it, null, options) }
            }.getOrNull()
        }
    }
    SntchSheet(visible = showTerms, onDismiss = { showTerms = false }) {
        Text("Terms and conditions", style = SntchType.PageTitle.copy(fontSize = 22.sp, lineHeight = 26.sp))
            Text("Status: draft · version SNTCH-TERMS-DRAFT-1 · not school-approved", style = SntchType.Subtitle)
            Text(
                "This preview text is not approved school policy. Acknowledgment here is temporary and is not saved as legal consent.",
                style = SntchType.Secondary.copy(fontSize = 13.sp),
            )
        Column(
            Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(RoundedCornerShape(12.dp))
                .background(Sn.Card).border(1.dp, Sn.Pale, RoundedCornerShape(12.dp))
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TermsClause("Draft policy", "The school must provide and approve the policy before it can be treated as consent.")
        }
        PrimaryButton("Accept terms", onClick = {
            onDraftChange(draft.copy(acceptedTerms = true))
            showTerms = false
        })
    }

    val steps = listOf("Personal details", "Academic details", "Account", "Review")
    AuthColumn(bottomPadding = 64.dp) {
        AuthTopBar("Create profile", onBack = {
            if (!busy) {
                stepError = null
                if (step == 0) onBack() else step--
            }
        })
        Spacer(Modifier.height(16.dp))
        Text("Step ${step + 1} of 4 · ${steps[step]}", style = SntchType.Secondary.copy(fontSize = 14.sp, lineHeight = 19.6.sp))
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().semantics {
                contentDescription = "Registration step ${step + 1} of four: ${steps[step]}"
                progressBarRangeInfo = ProgressBarRangeInfo((step + 1) / 4f, 0f..1f)
            },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            steps.indices.forEach { index ->
                val fill = if (index == step && step > 0) {
                    androidx.compose.runtime.key(step) {
                        rememberAuthEntrance(560, 0, androidx.compose.animation.core.CubicBezierEasing(.4f, 0f, .2f, 1f)).value
                    }
                } else if (index <= step) 1f else 0f
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Sn.Pale)) {
                    Box(Modifier.fillMaxWidth(fill).height(4.dp).background(Sn.Emerald))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        androidx.compose.runtime.key(step) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (step) {
                    0 -> {
                        RegistrationField(0, step) {
                            SntchField("Full name", draft.fullName, { onDraftChange(draft.copy(fullName = it)) })
                        }
                        ProfilePhotoSelector(
                            name = draft.fullName,
                            bitmap = photoBitmap,
                            onChoose = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            onRemove = { onDraftChange(draft.copy(photoUri = null)) },
                        )
                    }
                    1 -> {
                        RegistrationField(0, step) {
                            if (studentMode) {
                                SntchField("School ID", draft.studentNumber, { onDraftChange(draft.copy(studentNumber = it.take(24))) })
                            } else {
                                SntchField("Teacher ID", draft.teacherId, { onDraftChange(draft.copy(teacherId = it)) })
                            }
                        }
                        RegistrationField(1, step) {
                            SntchField("School email", draft.schoolEmail, { onDraftChange(draft.copy(schoolEmail = it)) }, keyboardType = KeyboardType.Email)
                        }
                        if (studentMode) {
                            RegistrationField(2, step) {
                                SntchField("Course", draft.program, { onDraftChange(draft.copy(program = it)) })
                            }
                            RegistrationField(3, step) {
                                SntchField("Year", draft.yearLevel, { onDraftChange(draft.copy(yearLevel = it)) })
                            }
                            RegistrationField(4, step) {
                                SntchField("Section", draft.section, { onDraftChange(draft.copy(section = it)) })
                            }
                        } else {
                            RegistrationField(2, step) {
                                SntchField("Department", draft.department, { onDraftChange(draft.copy(department = it)) })
                            }
                        }
                        RegistrationField(if (studentMode) 5 else 3, step) {
                            SntchField("School", draft.school, { onDraftChange(draft.copy(school = it)) })
                        }
                    }
                    2 -> {
                        RegistrationField(0, step) {
                            Text(
                                "Sign in with your ${if (studentMode) "student" else "teacher"} academic ID and a local passcode.",
                                style = SntchType.Subtitle,
                            )
                        }
                        RegistrationField(1, step) {
                            AuthPasswordField(
                                "Passcode", draft.passcode, { onDraftChange(draft.copy(passcode = it.take(128))) },
                                helper = "At least 6 characters.",
                            )
                        }
                        RegistrationField(2, step) {
                            AuthPasswordField(
                                "Confirm password", draft.confirmPasscode, { onDraftChange(draft.copy(confirmPasscode = it.take(128))) },
                                helper = "Type it again to confirm.",
                            )
                        }
                    }
                    else -> {
                        val values = buildList {
                            add("Full name" to draft.fullName)
                            add((if (studentMode) "School ID" else "Teacher ID") to if (studentMode) draft.studentNumber else draft.teacherId)
                            add("School email" to draft.schoolEmail)
                            if (studentMode) {
                                add("Course" to draft.program)
                                add("Year" to draft.yearLevel)
                                add("Section" to draft.section)
                            } else {
                                add("Department" to draft.department)
                            }
                            add("School" to draft.school)
                            add("Profile image" to if (draft.photoUri != null) "Selected" else "Initials")
                            add(
                                "Terms status" to if (draft.acceptedTerms) {
                                    "Draft SNTCH-TERMS-DRAFT-1 acknowledged · not saved"
                                } else {
                                    "Not acknowledged"
                                },
                            )
                        }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Sn.Card)
                                .border(1.dp, Sn.Pale, RoundedCornerShape(8.dp)).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            values.forEachIndexed { index, (label, value) ->
                                RegistrationField(index, step) { ReviewValue(label, value) }
                            }
                        }
                        RegistrationField(values.size, step) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = draft.acceptedTerms,
                                    onCheckedChange = { onDraftChange(draft.copy(acceptedTerms = it)) },
                                    colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = Sn.Forest),
                                )
                                Text("I acknowledge this draft ", style = SntchType.Secondary.copy(fontSize = 15.sp))
                                Text(
                                    "terms status",
                                    style = SntchType.Secondary.copy(
                                        color = Sn.Forest,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                                    ),
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { showTerms = true }.padding(vertical = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (error != null || stepError != null) {
            Spacer(Modifier.height(14.dp))
            ErrorText(error ?: stepError)
        }
        AuthGrow()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(
                "Previous",
                {
                    stepError = null
                    if (step > 0) step-- else onBack()
                },
                Modifier.weight(1f),
                enabled = !busy,
            )
            if (step < 3) {
                PrimaryButton(
                    "Continue",
                    {
                        if (validateStep(step, studentMode, draft)) {
                            stepError = null
                            step++
                        } else {
                            stepError = when (step) {
                                0 -> when {
                                    draft.fullName.trim().length < 2 -> "Enter your full name."
                                    else -> "Check your personal details."
                                }
                                1 -> if (studentMode) "Complete your school, email, student number, program, year and section."
                                    else "Complete your school, email, teacher ID and department."
                                else -> when {
                                    draft.passcode.length < 6 -> "Choose a passcode with at least 6 characters."
                                    draft.passcode != draft.confirmPasscode -> "The passcodes do not match."
                                    else -> "Check your account details."
                                }
                            }
                        }
                    },
                    Modifier.weight(1f),
                    enabled = !busy,
                )
            } else {
                PrimaryButton("Create profile", {
                    if (draft.acceptedTerms) onCreate()
                    else stepError = "Review and acknowledge the displayed draft terms status to continue."
                }, Modifier.weight(1f), enabled = !busy, loading = busy)
            }
        }
    }
}

@Composable
private fun RegistrationField(index: Int, step: Int, content: @Composable () -> Unit) {
    val entrance = rememberAuthEntrance(460, (if (step == 0) 120 else 260) + index * 70)
    Box(Modifier.fillMaxWidth().authRise(entrance, 14.dp)) { content() }
}

@Composable
private fun TermsClause(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = SntchType.RowTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold))
        Text(body, style = SntchType.Field.copy(fontSize = 15.sp, lineHeight = 21.75.sp))
    }
}

@Composable
private fun ProfilePhotoSelector(
    name: String,
    bitmap: android.graphics.Bitmap?,
    onChoose: () -> Unit,
    onRemove: () -> Unit,
) {
    val selected = bitmap != null
    val initials = initialsOf(name)
    val ring = if (selected) Modifier.border(2.dp, Sn.Emerald, CircleShape).padding(2.dp)
        .border(2.dp, Color.White, CircleShape).padding(2.dp) else Modifier
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier.size(64.dp).then(ring).clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF34D399), Sn.Forest))),
            contentAlignment = Alignment.Center,
        ) {
            val reduceMotion = LocalReduceMotion.current
            AnimatedContent(
                targetState = bitmap to initials,
                transitionSpec = {
                    if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                    else (fadeIn(tween(280)) + scaleIn(tween(280), initialScale = .7f))
                        .togetherWith(fadeOut(tween(160)) + scaleOut(tween(160), targetScale = .7f))
                },
                label = "profile-avatar",
            ) { (image, letters) ->
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    if (image != null) {
                        Image(
                            image.asImageBitmap(),
                            contentDescription = "Selected profile photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else if (letters.isEmpty()) {
                        androidx.compose.foundation.Canvas(Modifier.size(28.dp)) {
                            val unit = size.width / 24
                            val stroke = 1.8f * unit
                            drawCircle(Sn.Bg, radius = 4 * unit, center = Offset(12 * unit, 8 * unit), style = Stroke(stroke))
                            val shoulders = Path().apply {
                                moveTo(4 * unit, 21 * unit)
                                cubicTo(5.5f * unit, 17 * unit, 8.5f * unit, 15 * unit, 12 * unit, 15 * unit)
                                cubicTo(15.5f * unit, 15 * unit, 18.5f * unit, 17 * unit, 20 * unit, 21 * unit)
                            }
                            drawPath(shoulders, Sn.Bg, style = Stroke(stroke, cap = StrokeCap.Round))
                        }
                    } else {
                        Text(letters, style = SntchType.PageTitle.copy(color = Sn.Bg, fontSize = 22.sp, lineHeight = 24.sp))
                    }
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Profile image (optional)", style = SntchType.Secondary.copy(fontSize = 14.sp, lineHeight = 19.6.sp))
            GhostButton(if (selected) "Replace image" else "Choose image", onChoose, modifier = Modifier.widthIn(max = 132.dp))
            if (selected) GhostButton("Remove", onRemove, modifier = Modifier.widthIn(max = 100.dp))
        }
    }
}

@Composable
private fun ReviewValue(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = SntchType.Secondary.copy(fontSize = 14.sp))
        Text(value.ifBlank { "Not provided" }, style = SntchType.Field.copy(fontSize = 17.sp))
    }
}

private fun validateStep(step: Int, studentMode: Boolean, draft: ProfileRegistrationDraft): Boolean = when (step) {
    0 -> draft.fullName.trim().length >= 2
    1 -> draft.school.isNotBlank() && draft.schoolEmail.contains('@') && if (studentMode) {
        draft.studentNumber.isNotBlank() && draft.program.isNotBlank() && draft.yearLevel.isNotBlank() && draft.section.isNotBlank()
    } else {
        draft.teacherId.isNotBlank() && draft.department.isNotBlank()
    }
    2 -> draft.passcode.length >= 6 && draft.passcode == draft.confirmPasscode
    else -> true
}
