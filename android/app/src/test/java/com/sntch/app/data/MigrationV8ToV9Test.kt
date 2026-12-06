package com.sntch.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigrationV8ToV9Test {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        context.deleteDatabase(DB_NAME)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun populatedV8DatabasePreservesQuestionAndAddsDefaultAuthoringJson() = runBlocking {
        val seeded = SntchDatabase.open(context)
        seeded.items().upsertQuestions(
            listOf(
                QuestionEntity(
                    key = "activity:existing#1",
                    itemKey = "activity:existing",
                    remoteId = 41,
                    position = 2,
                    type = "mc",
                    prompt = "Which answer was saved?",
                    options = """["A","B"]""",
                    correct = 1,
                    keys = """["teacher-only"]""",
                    imageBase64 = "cG5n",
                    imageMimeType = "image/png",
                    imageAltText = "A saved leaf",
                ),
            ),
        )
        seeded.close()
        downgradeQuestionsToV8()

        val migrated = SntchDatabase.open(context)
        try {
            val question = migrated.items().questions("activity:existing").single()
            assertEquals("activity:existing#1", question.key)
            assertEquals(41, question.remoteId)
            assertEquals(2, question.position)
            assertEquals("mc", question.type)
            assertEquals("Which answer was saved?", question.prompt)
            assertEquals("""["A","B"]""", question.options)
            assertEquals(1, question.correct)
            assertEquals("""["teacher-only"]""", question.keys)
            assertEquals("cG5n", question.imageBase64)
            assertEquals("image/png", question.imageMimeType)
            assertEquals("A saved leaf", question.imageAltText)
            assertEquals("{}", question.authoringJson)

            val raw = SQLiteDatabase.openDatabase(
                context.getDatabasePath(DB_NAME).path,
                null,
                SQLiteDatabase.OPEN_READONLY,
            )
            val authoringColumn = try {
                raw.rawQuery("PRAGMA table_info(`questions`)", null).use { cursor ->
                    var defaultValue: String? = null
                    while (cursor.moveToNext()) {
                        if (cursor.getString(cursor.getColumnIndexOrThrow("name")) == "authoringJson") {
                            defaultValue = cursor.getString(cursor.getColumnIndexOrThrow("dflt_value"))
                        }
                    }
                    defaultValue
                }
            } finally {
                raw.close()
            }
            assertEquals("'{}'", authoringColumn)
            assertNotNull(migrated.items().questions("activity:existing").single().authoring())
        } finally {
            migrated.close()
        }
    }

    private fun downgradeQuestionsToV8() {
        val file = context.getDatabasePath(DB_NAME)
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db.beginTransaction()
            try {
                db.execSQL("DROP INDEX IF EXISTS `index_questions_itemKey`")
                db.execSQL(
                    """CREATE TABLE `questions_v8` (
                        `key` TEXT NOT NULL,
                        `itemKey` TEXT NOT NULL,
                        `remoteId` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        `type` TEXT NOT NULL,
                        `prompt` TEXT NOT NULL,
                        `options` TEXT NOT NULL,
                        `correct` INTEGER NOT NULL,
                        `keys` TEXT NOT NULL,
                        `imageBase64` TEXT NOT NULL DEFAULT '',
                        `imageMimeType` TEXT NOT NULL DEFAULT '',
                        `imageAltText` TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY(`key`)
                    )""".trimIndent(),
                )
                db.execSQL(
                    """INSERT INTO `questions_v8` (
                        `key`, `itemKey`, `remoteId`, `position`, `type`, `prompt`,
                        `options`, `correct`, `keys`, `imageBase64`, `imageMimeType`, `imageAltText`
                    ) SELECT
                        `key`, `itemKey`, `remoteId`, `position`, `type`, `prompt`,
                        `options`, `correct`, `keys`, `imageBase64`, `imageMimeType`, `imageAltText`
                    FROM `questions`""".trimIndent(),
                )
                db.execSQL("DROP TABLE `questions`")
                db.execSQL("ALTER TABLE `questions_v8` RENAME TO `questions`")
                db.execSQL("CREATE INDEX `index_questions_itemKey` ON `questions` (`itemKey`)")
                db.execSQL("PRAGMA user_version = 8")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "sntch-cache.db"
    }
}
