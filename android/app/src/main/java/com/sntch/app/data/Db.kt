package com.sntch.app.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------------------
// Entities
// ---------------------------------------------------------------------------

@Entity(tableName = "students")
data class StudentEntity(
    @PrimaryKey val id: Int,
    val number: String,
    val name: String,
    val section: String,
    @ColumnInfo(defaultValue = "''") val email: String = "",
)

@Entity(tableName = "items")
data class ItemEntity(
    @PrimaryKey val key: String,
    val remoteId: Int,
    val kind: String,
    val title: String,
    val description: String,
    val instructions: String,
    val target: String,
    val status: String,
    val durationMin: Int,
    val passingPct: Int,
    val questionCount: Int,
)

@Entity(tableName = "questions", indices = [Index("itemKey")])
data class QuestionEntity(
    @PrimaryKey val key: String,
    val itemKey: String,
    val remoteId: Int,
    val position: Int,
    val type: String,
    val prompt: String,
    /** JSON array of options. */
    val options: String,
    val correct: Int,
    /** JSON array of accepted text answers. */
    val keys: String,
    /** Optional question image as a base64-encoded, bounded original asset. */
    @ColumnInfo(defaultValue = "''") val imageBase64: String = "",
    @ColumnInfo(defaultValue = "''") val imageMimeType: String = "",
    @ColumnInfo(defaultValue = "''") val imageAltText: String = "",
    /** Local-only authoring fields. Never included in student activity packages. */
    @ColumnInfo(defaultValue = "'{}'") val authoringJson: String = "{}",
)

@Entity(tableName = "attendance")
data class AttendanceEntity(
    @PrimaryKey val key: String,
    val date: String,
    val section: String,
    val studentId: Int,
    val status: String,
    val pendingSync: Boolean = false,
)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: Int,
    val code: String,
    val refType: String,
    val refId: Int,
    val title: String,
    val target: String,
    val state: String,
    val expiresInSec: Int,
    val createdMs: Long,
    val startedMs: Long,
    val endedMs: Long,
    /** Comma separated student ids. */
    val joined: String,
    val itemStatus: String,
) {
    fun joinedIds(): Set<Int> = joined.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

    val isOpen: Boolean get() = state == "live" || state == "paused" || state == "ready"
}

@Entity(tableName = "submissions")
data class SubmissionEntity(
    @PrimaryKey val key: String,
    val remoteId: Int,
    val refType: String,
    val refId: Int,
    val sessionId: Int,
    val studentId: Int,
    val studentName: String,
    val title: String,
    val status: String,
    val score: Int,
    val total: Int,
    val percent: Int,
    val passed: Boolean,
    val timeout: Boolean,
    val submittedMs: Long,
    val reviewed: Boolean,
    /** JSON object of question id to answer. */
    val answersJson: String = "",
    val pendingSync: Boolean = false,
    /** Local item key for an HTTPS v2 submission; empty for legacy records. */
    @ColumnInfo(defaultValue = "''") val v2ItemKey: String = "",
)

@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val atMs: Long,
    val text: String,
    val tone: String,
)

@Entity(tableName = "device")
data class DeviceEntity(
    @PrimaryKey val id: Int = 0,
    val firmware: String,
    val name: String,
    val ip: String,
    val ssid: String,
    val uptimeMs: Long,
    val students: Int,
    val openSessions: Int,
    val storageUsed: Long,
    val storageTotal: Long,
    val freeHeap: Long,
    val storageError: Boolean,
    val latencyMs: Int,
    val lastSyncMs: Long,
)

@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val clientId: String,
    val kind: String,
    /** JSON payload, interpreted by [OutboxRunner]. */
    val payload: String,
    val createdAt: Long,
    val attempts: Int = 0,
    /** pending | rejected | needsSignIn */
    val state: String = "pending",
    val lastError: String = "",
)

/** An answer saved on this device, keyed by student + item + question. */
@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey val key: String,
    val studentNumber: String,
    val itemKey: String,
    val questionId: Int,
    val value: String,
    val updatedAt: Long,
)

/** Work the controller offers to the signed-in student. */
@Entity(tableName = "work")
data class WorkEntity(
    @PrimaryKey val key: String,
    val remoteId: Int,
    val kind: String,
    val title: String,
    val instructions: String,
    val durationMin: Int,
    val passingPct: Int,
    val questionCount: Int,
    val status: String,
    val submitted: Boolean,
)

/**
 * An academic notification for one local profile. [profileKey] is the stable
 * role-qualified identity, never a device address. [targetType] is resolved to
 * a native route by the navigation host, so no route strings are persisted.
 */
@Entity(
    tableName = "notifications",
    indices = [Index("profileKey"), Index(value = ["dedupeKey"], unique = true)],
)
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileKey: String,
    val text: String,
    /** submission | result | receipt | work | session | classroom */
    val targetType: String,
    val targetKey: String,
    val atMs: Long,
    val read: Boolean = false,
    /** Controller-derived identity so the same event is never stored twice. */
    val dedupeKey: String,
)

/**
 * Teacher-owned association between a local activity and one HTTPS v2 run.
 * The controller owns the schedule and package receipt; this row owns which
 * local item was distributed so the app can retry idempotently.
 */
@Entity(tableName = "v2_runs", indices = [Index("itemKey")])
data class V2RunEntity(
    @PrimaryKey val runId: String,
    val classroomId: String,
    val activityId: String,
    val itemKey: String,
    val title: String,
    val startAtMs: Long,
    val deadlineAtMs: Long,
    val rulesVersion: Int,
    val activityCrc32: String,
    val activityBytes: Int,
    /** distributed | complete */
    val state: String,
    val createdAtMs: Long,
)

/**
 * Student-owned copy of a distributed activity. The payload is the exact
 * student-safe package received from the controller; answer keys are never
 * part of it. [state] tracks the local lifecycle independently of connectivity.
 */
@Entity(tableName = "activity_packages")
data class ActivityPackageEntity(
    @PrimaryKey val activityId: String,
    val runId: String,
    val classroomId: String,
    val title: String,
    val instructions: String,
    val kind: String,
    val durationMin: Int,
    val startAtMs: Long,
    val deadlineAtMs: Long,
    val rulesVersion: Int,
    val crc32: String,
    val payloadJson: String,
    /** downloaded | ready | uploading | hardware | delivered | confirmed */
    val state: String,
    val submissionId: String,
    /** JSON object of question id to answer. */
    val answersJson: String,
    val text: String,
    /** Immutable serialized submission retained so upload retries reuse identical bytes. */
    val finalizedPayloadBase64: String? = null,
    val finalizedAtMs: Long? = null,
    val updatedAtMs: Long,
    /** Same-boot wall/monotonic anchor for robust schedule checks. */
    val scheduleAnchorWallMs: Long? = null,
    val scheduleAnchorElapsedMs: Long? = null,
)

/** A student's explicit, versioned acceptance for one activity run. */
@Entity(
    tableName = "activity_acceptances",
    primaryKeys = ["profileId", "runId", "activityId"],
    indices = [Index("profileId")],
)
data class ActivityAcceptanceEntity(
    val profileId: String,
    val studentId: String,
    val runId: String,
    val activityId: String,
    val rulesVersion: Int,
    val acceptedAtMs: Long,
)

/** Teacher-side verified submission receipt and its opaque student payload. */
@Entity(tableName = "v2_submissions", indices = [Index("runId")])
data class V2SubmissionEntity(
    @PrimaryKey val submissionId: String,
    val runId: String,
    val activityId: String,
    val participantId: String,
    val studentNumber: String,
    val studentName: String,
    val crc32: String,
    val bytes: Int,
    val payloadJson: String,
    /** persisted | delivered | acknowledged */
    val state: String,
    val receivedAtMs: Long,
)

@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)

// ---------------------------------------------------------------------------
// DAOs
// ---------------------------------------------------------------------------

@Dao
interface StudentDao {
    @Query("SELECT * FROM students ORDER BY name")
    fun observe(): Flow<List<StudentEntity>>

    @Query("SELECT * FROM students")
    suspend fun all(): List<StudentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<StudentEntity>)

    @Query("DELETE FROM students")
    suspend fun clear()

    @Transaction
    suspend fun replace(rows: List<StudentEntity>) {
        clear()
        upsert(rows)
    }
}

@Dao
interface ItemDao {
    @Query("SELECT * FROM items ORDER BY title")
    fun observe(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE key = :key")
    fun observeOne(key: String): Flow<ItemEntity?>

    @Query("SELECT * FROM items")
    suspend fun all(): List<ItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<ItemEntity>)

    @Query("DELETE FROM items")
    suspend fun clear()

    @Transaction
    suspend fun replace(rows: List<ItemEntity>) {
        clear()
        upsert(rows)
    }

    @Query("SELECT * FROM questions WHERE itemKey = :itemKey ORDER BY position")
    fun observeQuestions(itemKey: String): Flow<List<QuestionEntity>>

    @Query("SELECT * FROM questions WHERE itemKey = :itemKey ORDER BY position")
    suspend fun questions(itemKey: String): List<QuestionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestions(rows: List<QuestionEntity>)

    @Query("DELETE FROM questions WHERE itemKey = :itemKey")
    suspend fun clearQuestions(itemKey: String)

    @Transaction
    suspend fun moveQuestions(oldItemKey: String, newItemKey: String) {
        val rows = questions(oldItemKey)
        clearQuestions(oldItemKey)
        upsertQuestions(
            rows.map { question ->
                question.copy(
                    key = "$newItemKey#${question.remoteId}",
                    itemKey = newItemKey,
                )
            },
        )
    }

    @Query("DELETE FROM items WHERE key = :key")
    suspend fun deleteByKey(key: String)
}

@Dao
interface AttendanceDao {
    @Query("SELECT * FROM attendance ORDER BY date DESC")
    fun observe(): Flow<List<AttendanceEntity>>

    @Query("SELECT * FROM attendance WHERE date = :date AND section = :section")
    fun observe(date: String, section: String): Flow<List<AttendanceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<AttendanceEntity>)

    @Query("DELETE FROM attendance WHERE pendingSync = 0")
    suspend fun clearConfirmed()

    @Query("UPDATE attendance SET pendingSync = 0 WHERE date = :date AND section = :section")
    suspend fun confirm(date: String, section: String)

    @Query("SELECT * FROM attendance WHERE pendingSync = 1")
    suspend fun pending(): List<AttendanceEntity>
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY id DESC")
    fun observe(): Flow<List<SessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<SessionEntity>)

    @Query("DELETE FROM sessions")
    suspend fun clear()

    @Transaction
    suspend fun replace(rows: List<SessionEntity>) {
        clear()
        upsert(rows)
    }
}

@Dao
interface SubmissionDao {
    @Query("SELECT * FROM submissions ORDER BY submittedMs DESC")
    fun observe(): Flow<List<SubmissionEntity>>

    @Query("SELECT * FROM submissions")
    suspend fun all(): List<SubmissionEntity>

    @Query("SELECT * FROM submissions WHERE pendingSync = 1")
    suspend fun pending(): List<SubmissionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: SubmissionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<SubmissionEntity>)

    @Query("DELETE FROM submissions WHERE pendingSync = 0")
    suspend fun clearConfirmed()

    @Query("DELETE FROM submissions WHERE key = :key")
    suspend fun delete(key: String)

    @Query("SELECT * FROM submissions WHERE key = :key")
    suspend fun find(key: String): SubmissionEntity?
}

@Dao
interface EventDao {
    @Query("SELECT * FROM events ORDER BY atMs DESC LIMIT 40")
    fun observe(): Flow<List<EventEntity>>

    @Query("DELETE FROM events")
    suspend fun clear()

    @Insert
    suspend fun insert(rows: List<EventEntity>)

    @Transaction
    suspend fun replace(rows: List<EventEntity>) {
        clear()
        insert(rows)
    }
}

@Dao
interface DeviceDao {
    @Query("SELECT * FROM device WHERE id = 0")
    fun observe(): Flow<DeviceEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: DeviceEntity)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox ORDER BY createdAt")
    fun observe(): Flow<List<OutboxEntity>>

    @Query("SELECT * FROM outbox WHERE state = 'pending' ORDER BY createdAt")
    suspend fun pending(): List<OutboxEntity>

    @Query("SELECT clientId FROM outbox WHERE state = 'pending' AND payload LIKE '%' || :localKey || '%'")
    suspend fun pendingIdsForLocalItem(localKey: String): List<String>

    @Query("SELECT COUNT(*) FROM outbox WHERE state = 'pending'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox WHERE state = 'pending'")
    suspend fun pendingCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(row: OutboxEntity)

    @Query("UPDATE outbox SET state = :state, lastError = :error, attempts = attempts + 1 WHERE clientId = :id")
    suspend fun mark(id: String, state: String, error: String)

    @Query("DELETE FROM outbox WHERE clientId = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM outbox WHERE clientId = :id AND state = 'pending'")
    suspend fun deletePending(id: String)
}

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts WHERE studentNumber = :student AND itemKey = :itemKey")
    suspend fun forItem(student: String, itemKey: String): List<DraftEntity>

    @Query("SELECT * FROM drafts WHERE studentNumber = :student")
    fun observeForStudent(student: String): Flow<List<DraftEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: DraftEntity)

    @Query("DELETE FROM drafts WHERE studentNumber = :student AND itemKey = :itemKey")
    suspend fun clear(student: String, itemKey: String)
}

@Dao
interface WorkDao {
    @Query("SELECT * FROM work ORDER BY title")
    fun observe(): Flow<List<WorkEntity>>

    @Query("SELECT * FROM work")
    suspend fun all(): List<WorkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<WorkEntity>)

    @Query("DELETE FROM work")
    suspend fun clear()

    @Transaction
    suspend fun replace(rows: List<WorkEntity>) {
        clear()
        upsert(rows)
    }
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE profileKey = :profileKey ORDER BY atMs DESC LIMIT 60")
    fun observe(profileKey: String): Flow<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE profileKey = :profileKey AND read = 0")
    fun observeUnread(profileKey: String): Flow<Int>

    @Query("SELECT dedupeKey FROM notifications WHERE profileKey = :profileKey")
    suspend fun dedupeKeys(profileKey: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: NotificationEntity): Long

    @Query("UPDATE notifications SET read = 1 WHERE id = :id AND profileKey = :profileKey")
    suspend fun markRead(id: Long, profileKey: String)

    @Query("UPDATE notifications SET read = 1 WHERE profileKey = :profileKey AND read = 0")
    suspend fun markAllRead(profileKey: String)

    @Query("DELETE FROM notifications WHERE profileKey = :profileKey")
    suspend fun clear(profileKey: String)
}

@Dao
interface V2RunDao {
    @Query("SELECT * FROM v2_runs ORDER BY createdAtMs DESC")
    fun observe(): Flow<List<V2RunEntity>>

    @Query("SELECT * FROM v2_runs WHERE itemKey = :itemKey ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun findForItem(itemKey: String): V2RunEntity?

    @Query("SELECT * FROM v2_runs WHERE runId = :runId LIMIT 1")
    suspend fun find(runId: String): V2RunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: V2RunEntity)

    @Query("UPDATE v2_runs SET state = :state WHERE runId = :runId")
    suspend fun setState(runId: String, state: String)
}

@Dao
interface ActivityPackageDao {
    @Query("SELECT * FROM activity_packages ORDER BY updatedAtMs DESC")
    fun observe(): Flow<List<ActivityPackageEntity>>

    @Query("SELECT * FROM activity_packages WHERE activityId = :activityId LIMIT 1")
    suspend fun find(activityId: String): ActivityPackageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: ActivityPackageEntity)

    @Query("UPDATE activity_packages SET answersJson = :answers, text = :text, state = :state, updatedAtMs = :atMs WHERE activityId = :activityId")
    suspend fun saveAnswers(activityId: String, answers: String, text: String, state: String, atMs: Long)

    @Query(
        """UPDATE activity_packages
           SET state = CASE
               WHEN state = 'confirmed' THEN 'confirmed'
               WHEN state = 'delivered' AND :state IN ('uploading', 'hardware') THEN 'delivered'
               WHEN state = 'hardware' AND :state = 'uploading' THEN 'hardware'
               ELSE :state
           END,
           updatedAtMs = MAX(updatedAtMs, :atMs)
           WHERE activityId = :activityId""",
    )
    suspend fun advanceReceiptState(activityId: String, state: String, atMs: Long)

    @Query("DELETE FROM activity_packages WHERE activityId = :activityId")
    suspend fun delete(activityId: String)
}

@Dao
interface ActivityAcceptanceDao {
    @Query(
        "SELECT * FROM activity_acceptances " +
            "WHERE profileId = :profileId AND runId = :runId AND activityId = :activityId LIMIT 1",
    )
    suspend fun find(profileId: String, runId: String, activityId: String): ActivityAcceptanceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: ActivityAcceptanceEntity)
}

@Dao
interface V2SubmissionDao {
    @Query("SELECT * FROM v2_submissions ORDER BY receivedAtMs DESC")
    fun observe(): Flow<List<V2SubmissionEntity>>

    @Query("SELECT * FROM v2_submissions WHERE runId = :runId ORDER BY receivedAtMs DESC")
    suspend fun forRun(runId: String): List<V2SubmissionEntity>

    @Query("SELECT * FROM v2_submissions WHERE submissionId = :submissionId LIMIT 1")
    suspend fun find(submissionId: String): V2SubmissionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: V2SubmissionEntity)
}

@Dao
interface MetaDao {
    @Query("SELECT value FROM meta WHERE key = :key")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: MetaEntity)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles WHERE profileId = :profileId LIMIT 1")
    suspend fun findById(profileId: String): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE role = :role AND academicId = :academicId LIMIT 1")
    suspend fun findByIdentity(role: String, academicId: String): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE role = :role ORDER BY fullName COLLATE NOCASE")
    suspend fun listByRole(role: String): List<ProfileEntity>

    @Query("SELECT * FROM profiles ORDER BY role, fullName COLLATE NOCASE")
    suspend fun listAll(): List<ProfileEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(profile: ProfileEntity)

    @Update(onConflict = OnConflictStrategy.ABORT)
    suspend fun update(profile: ProfileEntity)

    @Query("DELETE FROM profiles WHERE profileId = :profileId")
    suspend fun delete(profileId: String)
}

// ---------------------------------------------------------------------------
// Database
// ---------------------------------------------------------------------------

@Database(
    entities = [
        StudentEntity::class,
        ItemEntity::class,
        QuestionEntity::class,
        AttendanceEntity::class,
        SessionEntity::class,
        SubmissionEntity::class,
        EventEntity::class,
        DeviceEntity::class,
        OutboxEntity::class,
        DraftEntity::class,
        WorkEntity::class,
        MetaEntity::class,
        ProfileEntity::class,
        NotificationEntity::class,
        V2RunEntity::class,
        ActivityPackageEntity::class,
        ActivityAcceptanceEntity::class,
        V2SubmissionEntity::class,
    ],
    version = 10,
    exportSchema = false,
)
abstract class SntchDatabase : RoomDatabase() {
    abstract fun students(): StudentDao
    abstract fun items(): ItemDao
    abstract fun attendance(): AttendanceDao
    abstract fun sessions(): SessionDao
    abstract fun submissions(): SubmissionDao
    abstract fun events(): EventDao
    abstract fun device(): DeviceDao
    abstract fun outbox(): OutboxDao
    abstract fun drafts(): DraftDao
    abstract fun work(): WorkDao
    abstract fun meta(): MetaDao
    abstract fun profiles(): ProfileDao
    abstract fun notifications(): NotificationDao
    abstract fun v2Runs(): V2RunDao
    abstract fun activityPackages(): ActivityPackageDao
    abstract fun activityAcceptances(): ActivityAcceptanceDao
    abstract fun v2Submissions(): V2SubmissionDao

    companion object {
        private val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE students ADD COLUMN email TEXT NOT NULL DEFAULT ''")
            }
        }

        private val migration2To3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `profiles` (
                        `profileId` TEXT NOT NULL,
                        `role` TEXT NOT NULL,
                        `academicId` TEXT NOT NULL,
                        `fullName` TEXT NOT NULL,
                        `schoolEmail` TEXT NOT NULL,
                        `school` TEXT NOT NULL,
                        `department` TEXT NOT NULL,
                        `program` TEXT NOT NULL,
                        `yearLevel` TEXT NOT NULL,
                        `section` TEXT NOT NULL,
                        `profileImagePath` TEXT,
                        `credentialSalt` TEXT NOT NULL,
                        `credentialHash` TEXT NOT NULL,
                        `credentialIterations` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`)
                    )""".trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_profiles_role_academicId` " +
                        "ON `profiles` (`role`, `academicId`)",
                )
            }
        }

        private val migration3To4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `notifications` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `profileKey` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `targetType` TEXT NOT NULL,
                        `targetKey` TEXT NOT NULL,
                        `atMs` INTEGER NOT NULL,
                        `read` INTEGER NOT NULL,
                        `dedupeKey` TEXT NOT NULL
                    )""".trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_notifications_dedupeKey` " +
                        "ON `notifications` (`dedupeKey`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notifications_profileKey` " +
                        "ON `notifications` (`profileKey`)",
                )
            }
        }

        private val migration4To5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `v2_runs` (
                        `runId` TEXT NOT NULL,
                        `classroomId` TEXT NOT NULL,
                        `activityId` TEXT NOT NULL,
                        `itemKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `startAtMs` INTEGER NOT NULL,
                        `deadlineAtMs` INTEGER NOT NULL,
                        `rulesVersion` INTEGER NOT NULL,
                        `activityCrc32` TEXT NOT NULL,
                        `activityBytes` INTEGER NOT NULL,
                        `state` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`runId`)
                    )""".trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_v2_runs_itemKey` ON `v2_runs` (`itemKey`)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `activity_packages` (
                        `activityId` TEXT NOT NULL,
                        `runId` TEXT NOT NULL,
                        `classroomId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `instructions` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `durationMin` INTEGER NOT NULL,
                        `startAtMs` INTEGER NOT NULL,
                        `deadlineAtMs` INTEGER NOT NULL,
                        `rulesVersion` INTEGER NOT NULL,
                        `crc32` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `submissionId` TEXT NOT NULL,
                        `answersJson` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`activityId`)
                    )""".trimIndent(),
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `v2_submissions` (
                        `submissionId` TEXT NOT NULL,
                        `runId` TEXT NOT NULL,
                        `activityId` TEXT NOT NULL,
                        `participantId` TEXT NOT NULL,
                        `studentNumber` TEXT NOT NULL,
                        `studentName` TEXT NOT NULL,
                        `crc32` TEXT NOT NULL,
                        `bytes` INTEGER NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `receivedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`submissionId`)
                    )""".trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_v2_submissions_runId` ON `v2_submissions` (`runId`)",
                )
                db.execSQL(
                    "ALTER TABLE `submissions` ADD COLUMN `v2ItemKey` TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        private val migration5To6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `username` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `age` INTEGER")
                // Keep existing installs usable by treating their former sign-in ID
                // as the initial username. The original academic ID remains intact.
                db.execSQL("UPDATE `profiles` SET `username` = lower(`academicId`) WHERE `username` = ''")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_profiles_role_username` " +
                        "ON `profiles` (`role`, `username`)",
                )
            }
        }

        private val migration6To7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `activity_packages` ADD COLUMN `finalizedPayloadBase64` TEXT")
                db.execSQL("ALTER TABLE `activity_packages` ADD COLUMN `finalizedAtMs` INTEGER")
            }
        }

        private val migration7To8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `questions` ADD COLUMN `imageBase64` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `questions` ADD COLUMN `imageMimeType` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `questions` ADD COLUMN `imageAltText` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `activity_packages` ADD COLUMN `scheduleAnchorWallMs` INTEGER")
                db.execSQL("ALTER TABLE `activity_packages` ADD COLUMN `scheduleAnchorElapsedMs` INTEGER")
            }
        }

        private val migration8To9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `questions` ADD COLUMN `authoringJson` TEXT NOT NULL DEFAULT '{}'")
            }
        }

        private val migration9To10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `activity_acceptances` (
                        `profileId` TEXT NOT NULL,
                        `studentId` TEXT NOT NULL,
                        `runId` TEXT NOT NULL,
                        `activityId` TEXT NOT NULL,
                        `rulesVersion` INTEGER NOT NULL,
                        `acceptedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `runId`, `activityId`)
                    )""".trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_activity_acceptances_profileId` " +
                        "ON `activity_acceptances` (`profileId`)",
                )
            }
        }

        fun open(context: Context, databaseName: String = "sntch-cache.db"): SntchDatabase =
            Room.databaseBuilder(context, SntchDatabase::class.java, databaseName)
                .addMigrations(
                    migration1To2,
                    migration2To3,
                    migration3To4,
                    migration4To5,
                    migration5To6,
                    migration6To7,
                    migration7To8,
                    migration8To9,
                    migration9To10,
                )
                .build()
    }
}
