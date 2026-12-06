package com.sntch.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * One student-safe question. The current classroom wire contract supports
 * single-answer MC, short text and at most one attached image per question.
 * Answer keys, rubrics and other authoring metadata never travel to students.
 */
data class PackagedQuestion(
    val id: Int,
    /** mc | text */
    val type: String,
    val prompt: String,
    val options: List<String> = emptyList(),
    val image: PackagedImage? = null,
) {
    val isMultipleChoice: Boolean get() = type == "mc"
}

/** Inline image data keeps the package self-contained for verified offline use. */
data class PackagedImage(
    val mimeType: String,
    val altText: String,
    val base64: String,
) {
    fun bytes(): ByteArray = Base64.getDecoder().decode(base64)
}

/** The opaque activity payload the teacher writes and the student answers. */
data class ActivityPackage(
    val activityId: String,
    val title: String,
    val instructions: String,
    /** activity | exam */
    val kind: String,
    val durationMin: Int,
    val rulesVersion: Int,
    val questions: List<PackagedQuestion>,
) {
    fun encode(): ByteArray {
        require(questions.all { it.type == "mc" || it.type == "text" }) {
            "The activity package format supports multiple-choice and short-text questions only."
        }
        val hasImages = questions.any { it.image != null }
        val json = JSONObject()
        json.put("format", if (hasImages) FORMAT_WITH_MEDIA else FORMAT)
        .put("activityId", activityId)
        .put("title", title)
        .put("instructions", instructions)
        .put("kind", kind)
        .put("durationMin", durationMin)
        .put("rulesVersion", rulesVersion)
        .put(
            "questions",
            JSONArray().apply {
                questions.forEach { question ->
                    val entry = JSONObject()
                            .put("id", question.id)
                            .put("type", question.type)
                            .put("prompt", question.prompt)
                            .put("options", JSONArray(question.options))
                    question.image?.let { image ->
                        validateImage(image)
                        entry.put(
                            "image",
                            JSONObject()
                                .put("mimeType", image.mimeType)
                                .put("altText", image.altText)
                                .put("data", image.base64),
                        )
                    }
                    put(entry)
                }
            },
        )
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_PACKAGE_BYTES) { "Activity package exceeds the 512 KiB limit." }
        return bytes
    }

    companion object {
        const val FORMAT = "sntch.activity/1"
        const val FORMAT_WITH_MEDIA = "sntch.activity/2"
        const val MAX_PACKAGE_BYTES = 512 * 1024
        const val MAX_IMAGE_BYTES = 128 * 1024
        val SUPPORTED_IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/webp")

        fun from(entity: ItemEntity, questions: List<QuestionEntity>, rulesVersion: Int): ActivityPackage =
            ActivityPackage(
                activityId = "",
                title = entity.title,
                instructions = entity.instructions,
                kind = if (entity.kind == "exam") "exam" else "activity",
                durationMin = entity.durationMin,
                rulesVersion = rulesVersion,
                questions = questions.sortedBy { it.position }.mapIndexed { index, question ->
                    require(question.type == "mc" || question.type == "text") {
                        "The classroom firmware does not support ${questionTypeLabel(question.type)} questions yet. " +
                            "The question is saved locally and was not converted."
                    }
                    require(question.type != "mc" || !question.authoring().multipleAnswers) {
                        "This firmware supports one correct option per multiple-choice question. " +
                            "The question remains saved locally and was not simplified."
                    }
                    PackagedQuestion(
                        id = index + 1,
                        type = question.type,
                        prompt = question.prompt,
                        options = if (question.type == "mc") parseStrings(question.options) else emptyList(),
                        image = question.imageBase64.takeIf(String::isNotBlank)?.let {
                            PackagedImage(question.imageMimeType, question.imageAltText, it)
                        },
                    )
                },
            )

        fun decode(bytes: ByteArray): ActivityPackage = decode(bytes.toString(Charsets.UTF_8))

        fun decode(json: String): ActivityPackage {
            val root = JSONObject(json)
            require(json.toByteArray(Charsets.UTF_8).size <= MAX_PACKAGE_BYTES) {
                "Activity package exceeds the 512 KiB limit."
            }
            val format = root.optString("format")
            require(format == FORMAT || format == FORMAT_WITH_MEDIA) {
                "This activity package format is not supported."
            }
            val questions = root.optJSONArray("questions").objectsOrEmpty().map { question ->
                val type = question.optString("type", "text")
                require(type == "mc" || type == "text") {
                    "The activity package contains an unsupported question type: ${questionTypeLabel(type)}. " +
                        "It cannot be safely rendered as a short-text question."
                }
                PackagedQuestion(
                    id = question.optInt("id"),
                    type = type,
                    prompt = question.optString("prompt"),
                    options = question.optJSONArray("options").stringsOrEmpty(),
                    image = question.optJSONObject("image")?.let { image ->
                        PackagedImage(
                            mimeType = image.optString("mimeType"),
                            altText = image.optString("altText"),
                            base64 = image.optString("data"),
                        ).also(::validateImage)
                    },
                )
            }
            require((format == FORMAT_WITH_MEDIA) == questions.any { it.image != null }) {
                "Image-bearing activities require the compatible /2 package format."
            }
            return ActivityPackage(
                activityId = root.optString("activityId"),
                title = root.optString("title"),
                instructions = root.optString("instructions"),
                kind = root.optString("kind", "activity"),
                durationMin = root.optInt("durationMin"),
                rulesVersion = root.optInt("rulesVersion", 1),
                questions = questions,
            )
        }

        private fun validateImage(image: PackagedImage) {
            require(image.mimeType in SUPPORTED_IMAGE_TYPES) { "Unsupported activity image type." }
            require(image.altText.isNotBlank() && image.altText.length <= 240) {
                "Activity images need alternative text (maximum 240 characters)."
            }
            val decoded = runCatching { image.bytes() }
                .getOrElse { throw IllegalArgumentException("Activity image data is invalid.", it) }
            require(decoded.isNotEmpty() && decoded.size <= MAX_IMAGE_BYTES) {
                "Each activity image must be no larger than 128 KiB."
            }
            val signatureValid = when (image.mimeType) {
                "image/png" -> decoded.size >= 8 && decoded.sliceArray(0..7).contentEquals(
                    byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a),
                )
                "image/jpeg" -> decoded.size >= 3 && decoded[0] == 0xff.toByte() &&
                    decoded[1] == 0xd8.toByte() && decoded[2] == 0xff.toByte()
                "image/webp" -> decoded.size >= 12 &&
                    decoded.copyOfRange(0, 4).contentEquals("RIFF".toByteArray()) &&
                    decoded.copyOfRange(8, 12).contentEquals("WEBP".toByteArray())
                else -> false
            }
            require(signatureValid) { "Activity image bytes do not match their declared type." }
        }
    }
}

private fun questionTypeLabel(type: String): String = when (type) {
    "tf" -> "true/false"
    "enumeration" -> "enumeration"
    "essay" -> "essay"
    "fill_blanks" -> "fill-in-the-blanks"
    "matching" -> "matching"
    "ordering" -> "ordering"
    "image" -> "image-based"
    "four_pics_one_word" -> "4 Pics One Word"
    "questionnaire" -> "questionnaire"
    else -> type
}

/** The opaque answer payload the student uploads for one run. */
data class SubmissionPackage(
    val submissionId: String,
    val runId: String,
    val activityId: String,
    val studentNumber: String,
    val studentName: String,
    val submittedAtMs: Long,
    val answers: Map<String, String>,
    val text: String,
) {
    fun encode(): ByteArray = JSONObject()
        .put("format", FORMAT)
        .put("submissionId", submissionId)
        .put("runId", runId)
        .put("activityId", activityId)
        .put("studentNumber", studentNumber)
        .put("studentName", studentName)
        .put("submittedAtMs", submittedAtMs)
        .put("answers", JSONObject().apply { answers.forEach { (key, value) -> put(key, value) } })
        .put("text", text)
        .toString()
        .toByteArray(Charsets.UTF_8)

    companion object {
        const val FORMAT = "sntch.submission/1"

        fun decode(bytes: ByteArray): SubmissionPackage {
            val root = JSONObject(bytes.toString(Charsets.UTF_8))
            require(root.optString("format") == FORMAT) { "The submission package format is not supported." }
            val answers = parseAnswers(root.optJSONObject("answers") ?: JSONObject())
            return SubmissionPackage(
                submissionId = root.optString("submissionId"),
                runId = root.optString("runId"),
                activityId = root.optString("activityId"),
                studentNumber = root.optString("studentNumber"),
                studentName = root.optString("studentName"),
                submittedAtMs = root.optLong("submittedAtMs"),
                answers = answers,
                text = root.optString("text"),
            )
        }
    }
}

private fun JSONArray?.objectsOrEmpty(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONArray?.stringsOrEmpty(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }

private fun parseStrings(raw: String): List<String> = try {
    val array = JSONArray(raw)
    (0 until array.length()).map { array.optString(it) }
} catch (error: Exception) {
    emptyList()
}

private fun parseAnswers(libObject: org.json.JSONObject): Map<String, String> {
    val map = mutableMapOf<String, String>()
    val iterator = libObject.keys()
    while (iterator.hasNext()) {
        val key = iterator.next()
        map[key] = libObject.optString(key)
    }
    return map
}
