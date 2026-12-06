package com.sntch.app.data

import android.database.sqlite.SQLiteConstraintException
import android.content.Context
import android.net.Uri
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.ColumnInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** The Room record keeps a salted verifier only; it never stores the credential itself. */
@Entity(
    tableName = "profiles",
    indices = [
        Index(value = ["role", "academicId"], unique = true),
        Index(value = ["role", "username"]),
    ],
)
data class ProfileEntity(
    @PrimaryKey val profileId: String,
    val role: String,
    val academicId: String,
    val fullName: String,
    val schoolEmail: String,
    val school: String,
    val department: String,
    val program: String,
    val yearLevel: String,
    val section: String,
    val profileImagePath: String?,
    val credentialSalt: String,
    val credentialHash: String,
    val credentialIterations: Int,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    @ColumnInfo(defaultValue = "''") val username: String = "",
    val age: Int? = null,
)

/** Safe profile projection: credential salt and verifier are not exposed to Compose. */
data class LocalProfile(
    val profileId: String,
    val role: String,
    val academicId: String,
    val fullName: String,
    val schoolEmail: String,
    val school: String,
    val department: String,
    val program: String,
    val yearLevel: String,
    val section: String,
    val profileImagePath: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val age: Int? = null,
)

/** Values collected by the role-specific registration form. */
data class ProfileDraft(
    val role: String,
    val fullName: String,
    val teacherId: String = "",
    val studentNumber: String = "",
    val schoolEmail: String = "",
    val school: String,
    val department: String = "",
    val program: String = "",
    val yearLevel: String = "",
    val section: String = "",
    val age: Int? = null,
    /** App-private path returned by [ProfileRepository.copyProfileImage]. */
    val profileImagePath: String? = null,
) {
    val academicId: String
        get() = if (role == ProfileRepository.ROLE_TEACHER) teacherId.trim() else studentNumber.trim()
}

/** Local, offline-first profile store with role-scoped identity and credential verification. */
class ProfileRepository(
    private val context: Context,
    private val dao: ProfileDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Update existing non-secret profile fields without requiring a credential reset. */
    suspend fun saveProfile(draft: ProfileDraft, credential: CharArray? = null, profileId: String? = null): LocalProfile =
        withContext(Dispatchers.IO) {
            validateDraft(draft)
            val id = profileId ?: UUID.randomUUID().toString()
            require(id.matches(PROFILE_ID_PATTERN)) { "Profile ID is invalid." }
            val existing = dao.findById(id)
            if (existing != null) {
                require(existing.role == draft.role) { "A profile cannot change its role." }
            }
            val academicId = draft.academicId.trim()
            val duplicateIdentity = dao.findByIdentity(draft.role, academicId)
            require(duplicateIdentity == null || duplicateIdentity.profileId == id) {
                "A profile with this ${if (draft.role == ROLE_STUDENT) "school ID" else "teacher ID"} already exists on this device."
            }
            val cleanCredential = credential?.copyOf()
            val verifier = if (cleanCredential != null) {
                try {
                    deriveCredential(cleanCredential)
                } finally {
                    cleanCredential.fill('\u0000')
                }
            } else {
                requireNotNull(existing) { "A credential is required for a new profile." }
                existing.credentialSalt to existing.credentialHash
            }
            val now = clock()
            val entity = ProfileEntity(
                profileId = id,
                role = draft.role,
                academicId = academicId,
                fullName = draft.fullName.trim(),
                schoolEmail = draft.schoolEmail.trim().lowercase(),
                school = draft.school.trim(),
                department = draft.department.trim(),
                program = draft.program.trim(),
                yearLevel = draft.yearLevel.trim(),
                section = draft.section.trim(),
                profileImagePath = draft.profileImagePath?.takeIf(String::isNotBlank),
                credentialSalt = verifier.first,
                credentialHash = verifier.second,
                credentialIterations = CREDENTIAL_ITERATIONS,
                createdAtMs = existing?.createdAtMs ?: now,
                updatedAtMs = now,
                // Retain the legacy column for Room compatibility; it mirrors the
                // academic ID and is never shown or accepted as a separate login.
                username = academicId.lowercase(),
                age = draft.age ?: existing?.age,
            )
            try {
                if (existing == null) dao.insert(entity) else dao.update(entity)
            } catch (failure: SQLiteConstraintException) {
                // Keep a race between the preflight query and insert from surfacing
                // SQLite's implementation detail (notably error code 2067) in the UI.
                val identityOwner = dao.findByIdentity(entity.role, entity.academicId)
                if (identityOwner != null && identityOwner.profileId != id) {
                    throw IllegalArgumentException(
                        "A profile with this ${if (draft.role == ROLE_STUDENT) "school ID" else "teacher ID"} already exists on this device.",
                        failure,
                    )
                }
                throw failure
            }
            existing?.profileImagePath?.takeIf { it != entity.profileImagePath }?.let(::deleteOwnedImage)
            entity.toLocalProfile()
        }

    suspend fun getProfile(profileId: String): LocalProfile? = withContext(Dispatchers.IO) {
        dao.findById(profileId)?.toLocalProfile()
    }

    suspend fun getProfile(role: String, academicId: String): LocalProfile? = withContext(Dispatchers.IO) {
        val checkedRole = normalizeRole(role)
        dao.findByIdentity(checkedRole, academicId.trim())?.toLocalProfile()
    }

    suspend fun authenticate(role: String, academicId: String, credential: CharArray): LocalProfile? =
        withContext(Dispatchers.IO) {
            val checkedRole = normalizeRole(role)
            val login = academicId.trim()
            val record = dao.findByIdentity(checkedRole, login)
                ?: return@withContext null
            val supplied = credential.copyOf()
            val actual = try {
                deriveCredential(supplied, record.credentialSalt, record.credentialIterations)
            } finally {
                supplied.fill('\u0000')
            }
            if (MessageDigest.isEqual(actual, record.credentialHash.decodeHex())) record.toLocalProfile() else null
        }

    suspend fun listProfiles(role: String? = null): List<LocalProfile> = withContext(Dispatchers.IO) {
        if (role == null) dao.listAll().map { it.toLocalProfile() }
        else dao.listByRole(normalizeRole(role)).map { it.toLocalProfile() }
    }

    suspend fun removeProfile(profileId: String) = withContext(Dispatchers.IO) {
        val record = dao.findById(profileId) ?: return@withContext
        dao.delete(profileId)
        record.profileImagePath?.let(::deleteOwnedImage)
    }

    /** Delete an app-owned image that was copied for a draft which was not saved. */
    suspend fun discardProfileImage(path: String) = withContext(Dispatchers.IO) {
        deleteOwnedImage(path)
    }

    /** Copies a picker URI into app-private storage so the image survives URI permission changes. */
    suspend fun copyProfileImage(uri: Uri): String = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri)
        require(mime?.startsWith("image/") == true) { "Choose an image file." }
        val directory = profileImageDirectory().apply {
            require(exists() || mkdirs()) { "Could not create private profile image storage." }
        }
        val file = File(directory, "profile-${UUID.randomUUID()}.img")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("The selected image could not be opened.")
            input.use { source ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var copied = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= MAX_PROFILE_IMAGE_BYTES) { "Profile images must be 5 MB or smaller." }
                        output.write(buffer, 0, count)
                    }
                    require(copied > 0) { "The selected image is empty." }
                    output.fd.sync()
                }
            }
            file.absolutePath
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }

    private fun validateDraft(draft: ProfileDraft) {
        require(draft.role == normalizeRole(draft.role)) { "Profile role must be normalized." }
        require(draft.fullName.trim().length in 1..100) { "Enter a name up to 100 characters." }
        require(draft.school.trim().length in 1..120) { "Enter a school name." }
        require(draft.academicId.length in 1..64) { "Enter the academic ID for this profile." }
        require(draft.age == null || draft.age in 5..120) { "Enter an age from 5 to 120." }
        require(draft.schoolEmail.isBlank() || draft.schoolEmail.trim().length <= 254) { "School email is too long." }
        if (draft.schoolEmail.isNotBlank()) {
            require(EMAIL_PATTERN.matches(draft.schoolEmail.trim())) { "Enter a valid school email." }
        }
        if (draft.role == ROLE_TEACHER) {
            require(draft.department.trim().length in 1..80) { "Enter a department." }
            require(EMAIL_PATTERN.matches(draft.schoolEmail.trim())) { "Enter a valid school email." }
            require(draft.studentNumber.isBlank()) { "Teacher profiles cannot contain a student number." }
        } else {
            require(draft.program.trim().length in 1..80) { "Enter a program." }
            require(draft.yearLevel.trim().length in 1..40) { "Enter a year or grade level." }
            require(draft.section.trim().length in 1..40) { "Enter a section." }
            require(draft.teacherId.isBlank()) { "Student profiles cannot contain a teacher ID." }
        }
        draft.profileImagePath?.let { path -> require(isOwnedImagePath(path)) { "Profile image must be stored in app-private storage." } }
    }

    private fun deriveCredential(value: CharArray): Pair<String, String> {
        require(value.size in MIN_CREDENTIAL_LENGTH..MAX_CREDENTIAL_LENGTH) {
            "Credential must contain 4 to 128 characters."
        }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val saltHex = salt.toHex()
        val hash = pbkdf2(value, salt, CREDENTIAL_ITERATIONS)
        return saltHex to hash.toHex()
    }

    private fun deriveCredential(value: CharArray, saltHex: String, iterations: Int): ByteArray {
        require(iterations in MIN_CREDENTIAL_ITERATIONS..MAX_CREDENTIAL_ITERATIONS) {
            "Stored credential verifier uses unsupported settings."
        }
        return pbkdf2(value, saltHex.decodeHex(), iterations)
    }

    private fun pbkdf2(value: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(value, salt, iterations, HASH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            salt.fill(0)
        }
    }

    private fun ProfileEntity.toLocalProfile() = LocalProfile(
        profileId = profileId,
        role = role,
        academicId = academicId,
        fullName = fullName,
        schoolEmail = schoolEmail,
        school = school,
        department = department,
        program = program,
        yearLevel = yearLevel,
        section = section,
        profileImagePath = profileImagePath,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
        age = age,
    )

    private fun profileImageDirectory() = File(context.filesDir, PROFILE_IMAGE_DIRECTORY)

    private fun isOwnedImagePath(path: String): Boolean = try {
        File(path).canonicalFile.parentFile == profileImageDirectory().canonicalFile
    } catch (_: Exception) {
        false
    }

    private fun deleteOwnedImage(path: String) {
        if (isOwnedImagePath(path)) File(path).delete()
    }

    private fun String.decodeHex(): ByteArray {
        require(length % 2 == 0 && matches(HEX_PATTERN)) { "Stored credential verifier is malformed." }
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        const val ROLE_TEACHER = "teacher"
        const val ROLE_STUDENT = "student"
        private const val PROFILE_IMAGE_DIRECTORY = "profile-images"
        private const val MAX_PROFILE_IMAGE_BYTES = 5L * 1024 * 1024
        private const val MIN_CREDENTIAL_LENGTH = 4
        private const val MAX_CREDENTIAL_LENGTH = 128
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256
        private const val CREDENTIAL_ITERATIONS = 210_000
        private const val MIN_CREDENTIAL_ITERATIONS = 100_000
        private const val MAX_CREDENTIAL_ITERATIONS = 1_000_000
        private val PROFILE_ID_PATTERN = Regex("[A-Za-z0-9_-]{8,64}")
        private val EMAIL_PATTERN = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
        private val HEX_PATTERN = Regex("[0-9a-fA-F]*")
        private val random = SecureRandom()

        private fun normalizeRole(role: String): String = role.trim().lowercase().also {
            require(it == ROLE_TEACHER || it == ROLE_STUDENT) { "Profile role must be teacher or student." }
        }
    }
}
