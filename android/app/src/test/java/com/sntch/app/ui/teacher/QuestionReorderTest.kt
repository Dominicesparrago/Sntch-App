package com.sntch.app.ui.teacher

import org.junit.Assert.assertEquals
import org.junit.Test

class QuestionReorderTest {
    @Test
    fun moveQuestionChangesOnlyTheRequestedOrderAndIgnoresOutOfRangeTargets() {
        val questions = mutableListOf("first", "second", "third")

        moveQuestion(questions, from = 0, to = 1)
        assertEquals(listOf("second", "first", "third"), questions)

        moveQuestion(questions, from = 2, to = 0)
        assertEquals(listOf("third", "second", "first"), questions)

        moveQuestion(questions, from = 0, to = 3)
        assertEquals(listOf("third", "second", "first"), questions)
    }
}
