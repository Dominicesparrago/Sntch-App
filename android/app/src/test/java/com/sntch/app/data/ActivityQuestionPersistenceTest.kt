package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ActivityQuestionPersistenceTest {
    private lateinit var database: SntchDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun movingDraftQuestionsToSyncedActivityKeepsTheirLocalAnswerKeys() = runBlocking {
        val dao = database.items()
        dao.upsertQuestions(
            listOf(
                QuestionEntity(
                    key = "local:draft#1",
                    itemKey = "local:draft",
                    remoteId = 1,
                    position = 0,
                    type = "mc",
                    prompt = "Which is correct?",
                    options = """["A","B"]""",
                    correct = 1,
                    keys = "[]",
                    imageBase64 = "cG5n",
                    imageMimeType = "image/png",
                    imageAltText = "A leaf",
                ),
            ),
        )

        dao.moveQuestions("local:draft", "activity:42")

        val saved = dao.questions("activity:42").single()
        assertEquals("activity:42#1", saved.key)
        assertEquals("activity:42", saved.itemKey)
        assertEquals(1, saved.correct)
        assertEquals("cG5n", saved.imageBase64)
        assertEquals("image/png", saved.imageMimeType)
        assertEquals("A leaf", saved.imageAltText)
        assertEquals(0, dao.questions("local:draft").size)
    }

    @Test
    fun localAuthoringFieldsRoundTripThroughQuestionRowsAndRemainLocal() {
        val details = QuestionAuthoring(
            multipleAnswers = true,
            correctOptions = listOf(0, 2),
            enumerationAnswers = listOf("Mercury", "Venus"),
            gradingGuide = "Teacher rubric",
            points = 8,
            blanks = listOf("water", "oxygen"),
            matchingPairs = listOf(MatchingPair("H2O", "water")),
            orderedItems = listOf("First", "Second"),
            additionalImages = listOf(LocalQuestionImage("image/png", "Blue image", "cG5n")),
            answerWord = "planet",
            questionnaireLabels = listOf("Low", "High"),
        )
        val draft = NewQuestion(
            type = "four_pics_one_word",
            prompt = "What connects these pictures?",
            authoring = details,
        )

        val stored = draft.toEntity("local:rich", position = 0, remoteId = 1)
        val reopened = stored.toNewQuestion()

        assertEquals(draft.type, reopened.type)
        assertEquals(draft.prompt, reopened.prompt)
        assertEquals(details, reopened.authoring)
        assertEquals(listOf("four_pics_one_word"), distributionBlockers(listOf(stored)))
        val multipleChoice = draft.copy(
            type = "mc",
            options = listOf("A", "B"),
            authoring = QuestionAuthoring(multipleAnswers = true, correctOptions = listOf(0, 1)),
        ).toEntity("local:rich", position = 1, remoteId = 2)
        assertEquals(listOf("multiple-answer MC"), distributionBlockers(listOf(multipleChoice)))
        assertEquals("{}", QuestionEntity(
            key = "legacy#1",
            itemKey = "legacy",
            remoteId = 1,
            position = 0,
            type = "text",
            prompt = "Older question",
            options = "[]",
            correct = 0,
            keys = "[]",
        ).authoringJson)
    }

    @Test
    fun legacySyncGateRejectsQuestionMediaThatTheWireFormatCannotCarry() {
        assertTrue(isLegacyWireQuestion(NewQuestion(type = "text", prompt = "Name it")))
        assertTrue(isLegacyWireQuestion(NewQuestion(type = "mc", prompt = "Pick one.")))
        assertFalse(
            isLegacyWireQuestion(
                NewQuestion(type = "text", prompt = "Name it", imageBase64 = "cG5n"),
            ),
        )
        assertFalse(
            isLegacyWireQuestion(
                NewQuestion(type = "mc", prompt = "Pick one.", imageBase64 = "cG5n"),
            ),
        )
    }

    @Test
    fun everyReferenceQuestionTypeRoundTripsAsLocalAuthoringData() {
        val types = listOf(
            "mc",
            "text",
            "tf",
            "enumeration",
            "essay",
            "fill_blanks",
            "matching",
            "ordering",
            "image",
            "four_pics_one_word",
            "questionnaire",
        )
        val details = QuestionAuthoring(
            multipleAnswers = false,
            correctOptions = listOf(1),
            trueFalseAnswer = false,
            acceptedAnswers = listOf("Answer", "Accepted answer"),
            enumerationAnswers = listOf("First", "Second"),
            gradingGuide = "Teacher-only grading guide",
            points = 4,
            blanks = listOf("one", "two"),
            matchingPairs = listOf(MatchingPair("left", "right")),
            orderedItems = listOf("first", "second"),
            additionalImages = listOf(LocalQuestionImage("image/png", "Picture", "cG5n")),
            answerWord = "leaf",
            questionnaireLabels = listOf("Never", "Sometimes", "Always"),
        )

        val drafts = types.mapIndexed { index, type ->
            NewQuestion(
                type = type,
                prompt = "Prompt $index",
                options = if (type == "mc") listOf("A", "B") else emptyList(),
                correct = if (type == "mc") 1 else 0,
                keys = if (type == "text") listOf("Accepted answer") else emptyList(),
                authoring = details,
            )
        }
        val stored = drafts.mapIndexed { index, question ->
            question.toEntity("local:all-types", position = index, remoteId = index + 1)
        }
        val reopened = stored.map(QuestionEntity::toNewQuestion)

        assertEquals(types, reopened.map(NewQuestion::type))
        assertEquals(drafts.map(NewQuestion::prompt), reopened.map(NewQuestion::prompt))
        assertEquals(drafts.map(NewQuestion::options), reopened.map(NewQuestion::options))
        assertEquals(drafts.map(NewQuestion::correct), reopened.map(NewQuestion::correct))
        assertEquals(drafts.map(NewQuestion::keys), reopened.map(NewQuestion::keys))
        assertEquals(List(types.size) { details }, reopened.map(NewQuestion::authoring))
        assertEquals(types.drop(2), distributionBlockers(stored))
    }
}
