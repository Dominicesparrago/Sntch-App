package com.sntch.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Exercises the real 3 -> 9 migration chain: a database created at v9, populated with
 * teacher/student records, stripped of the notifications table and downgraded to
 * user_version 3, then reopened through [SntchDatabase.open] so Room runs
 * each registered migration and validates the migrated schema.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MigrationV3ToV4Test {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun populatedV3DatabaseKeepsProfilesClassroomsActivitiesSubmissionsAndGrades() = runBlocking {
        seedAndDowngrade()

        val db = SntchDatabase.open(context)
        try {
            val profiles = db.profiles().listAll()
            assertEquals(2, profiles.size)
            assertEquals("Ada Reyes", profiles.first { it.role == "teacher" }.fullName)
            assertEquals("t-1", profiles.first { it.role == "teacher" }.username)
            assertEquals("1001", profiles.first { it.role == "student" }.username)
            assertNull(profiles.first { it.role == "student" }.age)
            assertEquals("Seeded School", profiles.first { it.role == "student" }.school)
            assertEquals("verifier-salt", profiles.first { it.role == "student" }.credentialSalt)

            val students = db.students().all()
            assertEquals(listOf(1001), students.map { it.id })
            assertEquals("Maria Santos", students.single().name)

            val activities = db.items().all()
            assertEquals(listOf("item-1"), activities.map { it.key })
            assertEquals("Photosynthesis check", activities.single().title)
            assertEquals(5, activities.single().questionCount)

            val submissions = db.submissions().all()
            assertEquals(1, submissions.size)
            assertEquals(8, submissions.single().score)
            assertEquals(10, submissions.single().total)
            assertEquals(80, submissions.single().percent)
            assertTrue(submissions.single().passed)
            assertEquals("{\"1\":\"B\"}", submissions.single().answersJson)
        } finally {
            db.close()
        }
    }

    @Test
    fun migrationCreatesDeduplicatedProfileIsolatedNotifications() = runBlocking {
        seedAndDowngrade()

        val db = SntchDatabase.open(context)
        try {
            val dao = db.notifications()
            val teacher = NotificationEntity(
                profileKey = "teacher:teacher-1",
                text = "Maria submitted Photosynthesis check",
                targetType = "submission",
                targetKey = "sub-1",
                atMs = 1_000,
                dedupeKey = "submission:sub-1",
            )
            val student = NotificationEntity(
                profileKey = "student:student-1",
                text = "Your result for Photosynthesis check is available",
                targetType = "result",
                targetKey = "item-1",
                atMs = 2_000,
                dedupeKey = "result:item-1",
            )
            assertEquals(1L, dao.insert(teacher))
            assertEquals(2L, dao.insert(student))
            // Same controller event must not be stored twice.
            assertEquals(-1L, dao.insert(teacher.copy(text = "duplicate delivery")))

            assertEquals("submission:sub-1", dao.dedupeKeys("teacher:teacher-1").single())
            assertEquals("result:item-1", dao.dedupeKeys("student:student-1").single())

            // Profile isolation: one profile's read state and clear never touch the other.
            assertEquals(1, dao.observeUnread("teacher:teacher-1").first())
            assertEquals(1, dao.observeUnread("student:student-1").first())
            dao.markAllRead("teacher:teacher-1")
            assertEquals(0, dao.observeUnread("teacher:teacher-1").first())
            assertEquals(1, dao.observeUnread("student:student-1").first())

            dao.clear("student:student-1")
            assertTrue(dao.dedupeKeys("student:student-1").isEmpty())
            assertEquals("submission:sub-1", dao.dedupeKeys("teacher:teacher-1").single())
            assertTrue(dao.observe("teacher:teacher-1").first().single().read)
        } finally {
            db.close()
        }
    }

    @Test
    fun reopeningAV4DatabaseDoesNotRunTheMigrationAgain() = runBlocking {
        seedAndDowngrade()

        val first = SntchDatabase.open(context)
        first.notifications().insert(sampleNotification())
        first.close()
        val reopened = SntchDatabase.open(context)
        try {
            assertNotNull(reopened.profiles().findById("student-1"))
            assertEquals(1, reopened.notifications().dedupeKeys("student:student-1").size)
        } finally {
            reopened.close()
        }
    }

    private suspend fun seedAndDowngrade() {
        val db = SntchDatabase.open(context)
        db.profiles().insert(
            ProfileEntity(
                profileId = "teacher-1",
                role = "teacher",
                academicId = "T-1",
                fullName = "Ada Reyes",
                schoolEmail = "ada@school.edu",
                school = "Seeded School",
                department = "Science",
                program = "",
                yearLevel = "",
                section = "",
                profileImagePath = null,
                credentialSalt = "salt",
                credentialHash = "hash",
                credentialIterations = 120_000,
                createdAtMs = 1,
                updatedAtMs = 2,
            ),
        )
        db.profiles().insert(
            ProfileEntity(
                profileId = "student-1",
                role = "student",
                academicId = "1001",
                fullName = "Maria Santos",
                schoolEmail = "maria@school.edu",
                school = "Seeded School",
                department = "",
                program = "STEM",
                yearLevel = "9",
                section = "Sampaguita",
                profileImagePath = null,
                credentialSalt = "verifier-salt",
                credentialHash = "verifier-hash",
                credentialIterations = 120_000,
                createdAtMs = 3,
                updatedAtMs = 4,
            ),
        )
        db.students().upsert(
            listOf(StudentEntity(id = 1001, number = "001", name = "Maria Santos", section = "Sampaguita")),
        )
        db.items().upsert(
            listOf(
                ItemEntity(
                    key = "item-1",
                    remoteId = 7,
                    kind = "activity",
                    title = "Photosynthesis check",
                    description = "Short quiz",
                    instructions = "Answer all items",
                    target = "Sampaguita",
                    status = "published",
                    durationMin = 20,
                    passingPct = 75,
                    questionCount = 5,
                ),
            ),
        )
        db.submissions().upsert(
            SubmissionEntity(
                key = "sub-1",
                remoteId = 11,
                refType = "activity",
                refId = 7,
                sessionId = 0,
                studentId = 1001,
                studentName = "Maria Santos",
                title = "Photosynthesis check",
                status = "graded",
                score = 8,
                total = 10,
                percent = 80,
                passed = true,
                timeout = false,
                submittedMs = 5_000,
                reviewed = true,
                answersJson = "{\"1\":\"B\"}",
            ),
        )
        db.close()

        val file = context.getDatabasePath(DB_NAME)
        val raw = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            // Rewind the current schema to v3 before asking Room to run 3 -> 9.
            // Changing user_version alone leaves later columns and tables behind.
            raw.execSQL("DROP TABLE IF EXISTS notifications")
            raw.execSQL("DROP TABLE IF EXISTS v2_submissions")
            raw.execSQL("DROP TABLE IF EXISTS activity_packages")
            raw.execSQL("DROP TABLE IF EXISTS v2_runs")
            downgradeQuestionsToV3(raw)
            downgradeSubmissionsToV3(raw)
            downgradeProfilesToV3(raw)
            raw.version = 3
        } finally {
            raw.close()
        }
    }

    private fun downgradeQuestionsToV3(db: SQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `index_questions_itemKey`")
        db.execSQL(
            """CREATE TABLE `questions_v3` (
                `key` TEXT NOT NULL,
                `itemKey` TEXT NOT NULL,
                `remoteId` INTEGER NOT NULL,
                `position` INTEGER NOT NULL,
                `type` TEXT NOT NULL,
                `prompt` TEXT NOT NULL,
                `options` TEXT NOT NULL,
                `correct` INTEGER NOT NULL,
                `keys` TEXT NOT NULL,
                PRIMARY KEY(`key`)
            )""".trimIndent(),
        )
        db.execSQL(
            """INSERT INTO `questions_v3` (
                `key`, `itemKey`, `remoteId`, `position`, `type`, `prompt`,
                `options`, `correct`, `keys`
            ) SELECT
                `key`, `itemKey`, `remoteId`, `position`, `type`, `prompt`,
                `options`, `correct`, `keys`
            FROM `questions`""".trimIndent(),
        )
        db.execSQL("DROP TABLE `questions`")
        db.execSQL("ALTER TABLE `questions_v3` RENAME TO `questions`")
        db.execSQL("CREATE INDEX `index_questions_itemKey` ON `questions` (`itemKey`)")
    }

    private fun downgradeProfilesToV3(db: SQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `index_profiles_role_username`")
        db.execSQL(
            """CREATE TABLE `profiles_v3` (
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
            """INSERT INTO `profiles_v3` (
                `profileId`, `role`, `academicId`, `fullName`, `schoolEmail`, `school`,
                `department`, `program`, `yearLevel`, `section`, `profileImagePath`,
                `credentialSalt`, `credentialHash`, `credentialIterations`, `createdAtMs`, `updatedAtMs`
            )
            SELECT
                `profileId`, `role`, `academicId`, `fullName`, `schoolEmail`, `school`,
                `department`, `program`, `yearLevel`, `section`, `profileImagePath`,
                `credentialSalt`, `credentialHash`, `credentialIterations`, `createdAtMs`, `updatedAtMs`
            FROM `profiles`""".trimIndent(),
        )
        db.execSQL("DROP TABLE `profiles`")
        db.execSQL("ALTER TABLE `profiles_v3` RENAME TO `profiles`")
        db.execSQL(
            "CREATE UNIQUE INDEX `index_profiles_role_academicId` ON `profiles` (`role`, `academicId`)",
        )
    }

    private fun downgradeSubmissionsToV3(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE `submissions_v3` (
                `key` TEXT NOT NULL,
                `remoteId` INTEGER NOT NULL,
                `refType` TEXT NOT NULL,
                `refId` INTEGER NOT NULL,
                `sessionId` INTEGER NOT NULL,
                `studentId` INTEGER NOT NULL,
                `studentName` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `score` INTEGER NOT NULL,
                `total` INTEGER NOT NULL,
                `percent` INTEGER NOT NULL,
                `passed` INTEGER NOT NULL,
                `timeout` INTEGER NOT NULL,
                `submittedMs` INTEGER NOT NULL,
                `reviewed` INTEGER NOT NULL,
                `answersJson` TEXT NOT NULL,
                `pendingSync` INTEGER NOT NULL,
                PRIMARY KEY(`key`)
            )""".trimIndent(),
        )
        db.execSQL(
            """INSERT INTO `submissions_v3` (
                `key`, `remoteId`, `refType`, `refId`, `sessionId`, `studentId`,
                `studentName`, `title`, `status`, `score`, `total`, `percent`,
                `passed`, `timeout`, `submittedMs`, `reviewed`, `answersJson`, `pendingSync`
            )
            SELECT
                `key`, `remoteId`, `refType`, `refId`, `sessionId`, `studentId`,
                `studentName`, `title`, `status`, `score`, `total`, `percent`,
                `passed`, `timeout`, `submittedMs`, `reviewed`, `answersJson`, `pendingSync`
            FROM `submissions`""".trimIndent(),
        )
        db.execSQL("DROP TABLE `submissions`")
        db.execSQL("ALTER TABLE `submissions_v3` RENAME TO `submissions`")
    }

    private fun sampleNotification() = NotificationEntity(
        profileKey = "student:student-1",
        text = "Result ready",
        targetType = "result",
        targetKey = "item-1",
        atMs = 9_000,
        dedupeKey = "result:item-1",
    )

    private companion object {
        const val DB_NAME = "sntch-cache.db"
    }
}
