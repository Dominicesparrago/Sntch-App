package com.sntch.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Teacher-only fields for question types that the current classroom firmware
 * does not understand. This model is stored locally and is never sent to a
 * controller or included in a student-safe package.
 */
data class QuestionAuthoring(
    val multipleAnswers: Boolean = false,
    val correctOptions: List<Int> = emptyList(),
    val trueFalseAnswer: Boolean? = null,
    val acceptedAnswers: List<String> = emptyList(),
    val enumerationAnswers: List<String> = emptyList(),
    val gradingGuide: String = "",
    val points: Int = 1,
    val blanks: List<String> = emptyList(),
    val matchingPairs: List<MatchingPair> = emptyList(),
    val orderedItems: List<String> = emptyList(),
    val additionalImages: List<LocalQuestionImage> = emptyList(),
    val answerWord: String = "",
    val questionnaireLabels: List<String> = emptyList(),
) {
    fun encode(): String = JSONObject()
        .put("multipleAnswers", multipleAnswers)
        .put("correctOptions", JSONArray(correctOptions))
        .put("trueFalseAnswer", trueFalseAnswer)
        .put("acceptedAnswers", JSONArray(acceptedAnswers))
        .put("enumerationAnswers", JSONArray(enumerationAnswers))
        .put("gradingGuide", gradingGuide)
        .put("points", points)
        .put("blanks", JSONArray(blanks))
        .put("matchingPairs", JSONArray().apply {
            matchingPairs.forEach { put(JSONObject().put("left", it.left).put("right", it.right)) }
        })
        .put("orderedItems", JSONArray(orderedItems))
        .put("additionalImages", JSONArray().apply {
            additionalImages.forEach {
                put(JSONObject().put("mimeType", it.mimeType).put("altText", it.altText).put("base64", it.base64))
            }
        })
        .put("answerWord", answerWord)
        .put("questionnaireLabels", JSONArray(questionnaireLabels))
        .toString()

    companion object {
        fun decode(raw: String): QuestionAuthoring = runCatching {
            val json = JSONObject(raw)
            QuestionAuthoring(
                multipleAnswers = json.optBoolean("multipleAnswers"),
                correctOptions = json.optJSONArray("correctOptions").let { array ->
                    if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optInt(it).takeIf { value -> value >= 0 } }
                },
                trueFalseAnswer = if (json.isNull("trueFalseAnswer")) null else json.optBoolean("trueFalseAnswer"),
                acceptedAnswers = json.strings("acceptedAnswers"),
                enumerationAnswers = json.strings("enumerationAnswers"),
                gradingGuide = json.optString("gradingGuide"),
                points = json.optInt("points", 1).coerceAtLeast(1),
                blanks = json.strings("blanks"),
                matchingPairs = json.optJSONArray("matchingPairs").objectsOrEmpty().map {
                    MatchingPair(it.optString("left"), it.optString("right"))
                },
                orderedItems = json.strings("orderedItems"),
                additionalImages = json.optJSONArray("additionalImages").objectsOrEmpty().map {
                    LocalQuestionImage(it.optString("mimeType"), it.optString("altText"), it.optString("base64"))
                },
                answerWord = json.optString("answerWord"),
                questionnaireLabels = json.strings("questionnaireLabels"),
            )
        }.getOrDefault(QuestionAuthoring())
    }
}

data class MatchingPair(val left: String = "", val right: String = "")

data class LocalQuestionImage(val mimeType: String, val altText: String, val base64: String)

fun QuestionEntity.authoring(): QuestionAuthoring = QuestionAuthoring.decode(authoringJson)

private fun JSONObject.strings(name: String): List<String> =
    optJSONArray(name).let { array -> if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) } }

private fun JSONArray?.objectsOrEmpty(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** The legacy controller protocol supports MC and short text only. */
fun distributionBlockers(questions: List<QuestionEntity>): List<String> =
    questions.mapNotNull { question ->
        when (question.type) {
            "mc" -> if (question.authoring().multipleAnswers) "multiple-answer MC" else null
            "text" -> null
            else -> question.type
        }
    }.distinct()
