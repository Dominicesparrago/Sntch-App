package com.sntch.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.sntch.app.data.LocalProfile
import com.sntch.app.data.ProfileDraft
import com.sntch.app.data.ProfileRepository
import com.sntch.app.design.ConfirmSheet
import com.sntch.app.design.ErrorText
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Hairline
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.Sn
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchSheet
import com.sntch.app.design.SntchType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun LocalProfileScreenV2(
    profile: LocalProfile,
    repository: ProfileRepository,
    onChanged: (LocalProfile) -> Unit,
    onSignOut: () -> Unit,
    onControllerSettings: (() -> Unit)? = null,
) {
    val teacher = profile.role == ProfileRepository.ROLE_TEACHER
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var editingPasscode by remember(profile.profileId) { mutableStateOf(false) }
    var editingProfile by remember(profile.profileId) { mutableStateOf(false) }
    var editDraft by remember(profile.profileId) { mutableStateOf(profile.toDraft()) }
    var profileBusy by remember(profile.profileId) { mutableStateOf(false) }
    var profileError by remember(profile.profileId) { mutableStateOf<String?>(null) }
    var editingPhoto by remember(profile.profileId) { mutableStateOf(false) }
    var confirmingSignOut by remember(profile.profileId) { mutableStateOf(false) }
    var photoBusy by remember(profile.profileId) { mutableStateOf(false) }
    var photoError by remember(profile.profileId) { mutableStateOf<String?>(null) }
    var photo by remember(profile.profileImagePath) { mutableStateOf<Bitmap?>(null) }
    var candidateUri by remember(profile.profileId) { mutableStateOf<Uri?>(null) }
    var candidateBitmap by remember(profile.profileId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(profile.profileImagePath) {
        photo = profile.profileImagePath?.let { path ->
            withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        }
    }
    fun savePhoto(uri: Uri?) {
        if (photoBusy) return
        photoBusy = true
        photoError = null
        scope.launch {
            try {
                val updated = withContext(NonCancellable) {
                    val newPath = uri?.let { repository.copyProfileImage(it) }
                    try {
                        repository.saveProfile(profile.toDraft(newPath), profileId = profile.profileId)
                    } catch (failure: Exception) {
                        newPath?.let { repository.discardProfileImage(it) }
                        throw failure
                    }
                }
                onChanged(updated)
                editingPhoto = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                photoError = failure.message ?: "The profile image could not be saved."
            } finally {
                photoBusy = false
            }
        }
    }
    fun stageCandidate(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })
                    }
                }.getOrNull()
            }
            if (decoded == null) photoError = "The selected image could not be opened."
            else {
                photoError = null
                candidateUri = uri
                candidateBitmap = decoded
            }
        }
    }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> stageCandidate(uri) }
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val camera = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            scope.launch {
                val staged = withContext(Dispatchers.IO) {
                    runCatching {
                        val directory = File(context.cacheDir, "exports").apply { mkdirs() }
                        val file = File(directory, "profile-camera-${System.nanoTime()}.jpg")
                        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                        FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
                    }.getOrNull()
                }
                if (staged == null) photoError = "The camera image could not be prepared." else stageCandidate(staged)
            }
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        if (granted) camera.launch(null) else photoError = "Camera access was denied. You can still choose an image."
    }

    val details = buildList {
        add((if (teacher) "Teacher ID" else "School ID") to profile.academicId)
        add("School email" to profile.schoolEmail)
        if (teacher) {
            add("Department" to profile.department)
        } else {
            add("Course" to profile.program)
            add("Year" to profile.yearLevel)
            add("Section" to profile.section)
        }
        add("School" to profile.school)
    }
    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(profile.fullName, style = SntchType.PageTitle)
            Text(if (teacher) "Teacher profile" else "Student profile", style = SntchType.Subtitle)
        }
        val shape = RoundedCornerShape(12.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(Sn.Card).border(1.dp, Sn.Pale, shape)) {
            details.forEach { (label, value) ->
                ProfileRow(label, value)
                Hairline()
            }
            ProfileRow(
                "Profile image",
                if (profile.profileImagePath == null) "Initials" else "Selected",
                photo = photo,
                onClick = {
                    photoError = null
                    editingPhoto = true
                },
            )
        }
        GhostButton("Change passcode", { editingPasscode = true })
        GhostButton("Edit profile", {
            editDraft = profile.toDraft()
            profileError = null
            editingProfile = true
        })
        GhostButton("Sign out", { confirmingSignOut = true })
        onControllerSettings?.let { GhostButton("Device and controller", onClick = it) }
    }

    if (editingPasscode) {
        ChangeLocalPasscode(
            profile = profile,
            repository = repository,
            onSaved = {
                onChanged(it)
                editingPasscode = false
            },
            onDismiss = { editingPasscode = false },
        )
    }
    SntchSheet(
        visible = editingProfile,
        onDismiss = { if (!profileBusy) editingProfile = false },
    ) {
        Text("Edit profile", style = SntchType.SheetTitle)
        Text(
            "These details are saved only on this device. Changing your teacher or school ID also changes the ID you use to sign in. Your profile ID and role cannot be changed.",
            style = SntchType.Subtitle,
        )
        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SntchField("Full name", editDraft.fullName, { editDraft = editDraft.copy(fullName = it.take(100)) })
                if (teacher) {
                    SntchField("Teacher ID", editDraft.teacherId, {
                        editDraft = editDraft.copy(teacherId = it.take(64))
                    })
                } else {
                    SntchField("School ID", editDraft.studentNumber, {
                        editDraft = editDraft.copy(studentNumber = it.take(64))
                    })
                }
                SntchField(
                    "School email",
                    editDraft.schoolEmail,
                    { editDraft = editDraft.copy(schoolEmail = it.take(254)) },
                    keyboardType = KeyboardType.Email,
                )
                SntchField("School", editDraft.school, { editDraft = editDraft.copy(school = it.take(120)) })
                if (teacher) {
                    SntchField("Department", editDraft.department, {
                        editDraft = editDraft.copy(department = it.take(80))
                    })
                } else {
                    SntchField("Course", editDraft.program, {
                        editDraft = editDraft.copy(program = it.take(80))
                    })
                    SntchField("Year", editDraft.yearLevel, {
                        editDraft = editDraft.copy(yearLevel = it.take(40))
                    })
                    SntchField("Section", editDraft.section, {
                        editDraft = editDraft.copy(section = it.take(40))
                    })
                }
            }
        }
        ErrorText(profileError)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", { editingProfile = false }, Modifier.weight(1f), enabled = !profileBusy)
            PrimaryButton(
                "Save",
                onClick = {
                    if (profileBusy) return@PrimaryButton
                    profileError = null
                    profileBusy = true
                    scope.launch {
                        try {
                            val updated = repository.saveProfile(editDraft, profileId = profile.profileId)
                            onChanged(updated)
                            editingProfile = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            profileError = failure.message ?: "The profile could not be saved."
                        } finally {
                            profileBusy = false
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = !profileBusy,
                loading = profileBusy,
            )
        }
    }
    SntchSheet(visible = editingPhoto, onDismiss = { if (!photoBusy) editingPhoto = false }) {
        Text("Profile image", style = SntchType.SheetTitle)
        ErrorText(photoError)
        PrimaryButton(
            if (profile.profileImagePath == null) "Choose image" else "Replace image",
            { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            enabled = !photoBusy,
            loading = photoBusy,
        )
        GhostButton(
            "Take photo",
            {
                cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (cameraGranted) camera.launch(null) else cameraPermission.launch(Manifest.permission.CAMERA)
            },
            enabled = !photoBusy,
        )
        if (profile.profileImagePath != null) {
            GhostButton("Remove", { savePhoto(null) }, enabled = !photoBusy)
        }
        GhostButton("Close", { editingPhoto = false }, enabled = !photoBusy)
    }
    SntchSheet(
        visible = candidateUri != null,
        onDismiss = { if (!photoBusy) { candidateUri = null; candidateBitmap = null } },
    ) {
        Text("Preview and crop", style = SntchType.SheetTitle)
        Text("The image is centered and cropped to a square for your profile.", style = SntchType.Subtitle)
        candidateBitmap?.let { image ->
            Image(
                image.asImageBitmap(),
                contentDescription = "Square-crop preview of selected profile image",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(144.dp).clip(CircleShape).align(Alignment.CenterHorizontally),
            )
        }
        ErrorText(photoError)
        PrimaryButton("Use this crop", onClick = {
            val source = candidateUri ?: return@PrimaryButton
            scope.launch {
                val cropped = withContext(Dispatchers.IO) {
                    runCatching {
                        val original = context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it) }
                            ?: error("Image unavailable")
                        val edge = minOf(original.width, original.height)
                        val square = Bitmap.createBitmap(
                            original,
                            (original.width - edge) / 2,
                            (original.height - edge) / 2,
                            edge,
                            edge,
                        )
                        val directory = File(context.cacheDir, "exports").apply { mkdirs() }
                        val file = File(directory, "profile-crop-${System.nanoTime()}.jpg")
                        file.outputStream().use { square.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                        FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
                    }.getOrNull()
                }
                if (cropped == null) photoError = "The crop could not be saved. Choose another image."
                else {
                    candidateUri = null
                    candidateBitmap = null
                    savePhoto(cropped)
                }
            }
        }, enabled = !photoBusy, loading = photoBusy)
        GhostButton("Choose another", {
            candidateUri = null
            candidateBitmap = null
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }, enabled = !photoBusy)
    }
    ConfirmSheet(
        visible = confirmingSignOut,
        title = "Sign out",
        message = "Your profile and saved work stay on this device.",
        confirmLabel = "Sign out",
        onConfirm = onSignOut,
        onDismiss = { confirmingSignOut = false },
    )
}

@Composable
private fun ProfileRow(label: String, value: String, photo: Bitmap? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = SntchType.Field.copy(fontSize = 17.sp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (photo == null) {
                Text(
                    value.ifBlank { "Not provided" },
                    style = SntchType.Field.copy(fontSize = 17.sp),
                    textAlign = TextAlign.End,
                )
            } else {
                Image(
                    photo.asImageBitmap(),
                    contentScale = ContentScale.Crop,
                    contentDescription = "Selected profile image",
                    modifier = Modifier.size(36.dp).clip(CircleShape),
                )
            }
        }
    }
}

@Composable
private fun ChangeLocalPasscode(
    profile: LocalProfile,
    repository: ProfileRepository,
    onSaved: (LocalProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    var current by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun save() {
        if (busy) return
        error = when {
            current.isBlank() -> "Enter your current passcode."
            replacement.length < 6 -> "Choose a passcode with at least 6 characters."
            replacement != confirmation -> "The passcodes do not match."
            else -> null
        }
        if (error != null) return
        val currentCredential = current.toCharArray()
        val newCredential = replacement.toCharArray()
        busy = true
        scope.launch {
            try {
                val verified = repository.authenticate(profile.role, profile.academicId, currentCredential)
                if (verified == null || verified.profileId != profile.profileId) {
                    error = "The current passcode is incorrect."
                } else {
                    val updated = repository.saveProfile(
                        verified.toDraft(), credential = newCredential, profileId = verified.profileId,
                    )
                    onSaved(updated)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "The passcode could not be changed."
            } finally {
                currentCredential.fill('\u0000')
                newCredential.fill('\u0000')
                current = ""
                busy = false
            }
        }
    }

    SntchSheet(visible = true, onDismiss = { if (!busy) onDismiss() }) {
        Text("Change passcode", style = SntchType.SheetTitle)
        AuthPasswordField("Current passcode", current, { current = it.take(128) })
        AuthPasswordField("New passcode", replacement, { replacement = it.take(128) }, helper = "At least 6 characters.")
        AuthPasswordField("Confirm new passcode", confirmation, { confirmation = it.take(128) }, onSubmit = ::save)
        ErrorText(error)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f), enabled = !busy)
            PrimaryButton("Save", ::save, Modifier.weight(1f), enabled = !busy, loading = busy)
        }
    }
}

internal fun LocalProfile.toDraft(imagePath: String? = profileImagePath): ProfileDraft = ProfileDraft(
    role = role,
    fullName = fullName,
    age = age,
    teacherId = academicId.takeIf { role == ProfileRepository.ROLE_TEACHER }.orEmpty(),
    studentNumber = academicId.takeIf { role == ProfileRepository.ROLE_STUDENT }.orEmpty(),
    schoolEmail = schoolEmail,
    school = school,
    department = department,
    program = program,
    yearLevel = yearLevel,
    section = section,
    profileImagePath = imagePath,
)
