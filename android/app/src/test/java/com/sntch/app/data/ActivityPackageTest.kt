package com.sntch.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ActivityPackageTest {
    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
    )

    @Test
    fun textOnlyEncodingRemainsActivityV1() {
        val original = activity()
        val encoded = original.encode()

        assertTrue(encoded.toString(Charsets.UTF_8).contains(ActivityPackage.FORMAT))
        assertEquals(original, ActivityPackage.decode(encoded))
    }

    @Test
    fun imagePackageRoundTripsAndNeverIncludesAnswerKeys() {
        val image = PackagedImage(
            mimeType = "image/png",
            altText = "A leaf with five points",
            base64 = Base64.getEncoder().encodeToString(pngBytes),
        )
        val original = activity(image)

        val encoded = original.encode()
        val json = encoded.toString(Charsets.UTF_8)

        assertTrue(json.contains(ActivityPackage.FORMAT_WITH_MEDIA))
        assertFalse(json.contains("answerKey"))
        assertEquals(original, ActivityPackage.decode(encoded))
    }

    @Test
    fun rejectsUnsupportedOrMismatchedImageData() {
        val unsupported = PackagedImage("image/gif", "Diagram", Base64.getEncoder().encodeToString(pngBytes))
        val mismatched = PackagedImage("image/jpeg", "Diagram", Base64.getEncoder().encodeToString(pngBytes))

        assertThrows(IllegalArgumentException::class.java) { activity(unsupported).encode() }
        assertThrows(IllegalArgumentException::class.java) { activity(mismatched).encode() }
    }

    @Test
    fun rejectsImageWithoutAccessibleDescriptionAndOversizedImage() {
        val noDescription = PackagedImage("image/png", " ", Base64.getEncoder().encodeToString(pngBytes))
        val oversized = PackagedImage(
            "image/png",
            "Diagram",
            Base64.getEncoder().encodeToString(
                byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) +
                    ByteArray(ActivityPackage.MAX_IMAGE_BYTES),
            ),
        )

        assertThrows(IllegalArgumentException::class.java) { activity(noDescription).encode() }
        assertThrows(IllegalArgumentException::class.java) { activity(oversized).encode() }
    }

    @Test
    fun imageBearingPackageRoundTripsAtExactFirmwareByteLimitAndRejectsOneByteOver() {
        val image = PackagedImage(
            mimeType = "image/png",
            altText = "A leaf",
            base64 = Base64.getEncoder().encodeToString(pngBytes),
        )
        val template = activity(image).copy(
            questions = listOf(activity(image).questions.single().copy(prompt = "")),
        )
        val emptyPromptBytes = template.encode()
        val promptBytes = ActivityPackage.MAX_PACKAGE_BYTES - emptyPromptBytes.size
        assertTrue("The fixture must leave room for the exact-size prompt.", promptBytes > 0)

        val exactLimit = template.copy(
            questions = listOf(template.questions.single().copy(prompt = "x".repeat(promptBytes))),
        )
        val encoded = exactLimit.encode()

        assertEquals(ActivityPackage.MAX_PACKAGE_BYTES, encoded.size)
        assertTrue(encoded.toString(Charsets.UTF_8).contains(ActivityPackage.FORMAT_WITH_MEDIA))
        assertEquals(exactLimit, ActivityPackage.decode(encoded))
        assertEquals(pngBytes.toList(), ActivityPackage.decode(encoded).questions.single().image!!.bytes().toList())
        assertThrows(IllegalArgumentException::class.java) {
            exactLimit.copy(
                questions = listOf(exactLimit.questions.single().copy(prompt = "x".repeat(promptBytes + 1))),
            ).encode()
        }
    }

    @Test
    fun rejectsActivityFormatsNotImplementedByThisClient() {
        assertThrows(IllegalArgumentException::class.java) {
            ActivityPackage.decode("""{"format":"sntch.activity/3","questions":[]}""")
        }
    }

    @Test
    fun decoderRejectsFormatsThatWouldOtherwiseBeMisrenderedAsShortText() {
        listOf(
            "tf",
            "enumeration",
            "essay",
            "questionnaire",
            "four_pics_one_word",
        ).forEach { type ->
            assertThrows("$type must not be silently rendered as text", IllegalArgumentException::class.java) {
                ActivityPackage.decode(
                    """{"format":"${ActivityPackage.FORMAT}","questions":[{"id":1,"type":"$type","prompt":"Prompt"}]}""",
                )
            }
        }
    }

    @Test
    fun imagePayloadAndPackageFormatMustAgree() {
        val image = PackagedImage(
            mimeType = "image/png",
            altText = "Diagram",
            base64 = Base64.getEncoder().encodeToString(pngBytes),
        )
        val imagePayloadAsV1 = activity(image).encode().toString(Charsets.UTF_8)
            .replace(ActivityPackage.FORMAT_WITH_MEDIA, ActivityPackage.FORMAT)
        val textPayloadAsV2 = activity().encode().toString(Charsets.UTF_8)
            .replace(ActivityPackage.FORMAT, ActivityPackage.FORMAT_WITH_MEDIA)

        assertThrows(IllegalArgumentException::class.java) { ActivityPackage.decode(imagePayloadAsV1) }
        assertThrows(IllegalArgumentException::class.java) { ActivityPackage.decode(textPayloadAsV2) }
    }

    @Test
    fun unsupportedQuestionTypesCannotBeConvertedIntoTextPackages() {
        val item = ItemEntity(
            key = "local:item",
            remoteId = 0,
            kind = "activity",
            title = "Draft",
            description = "",
            instructions = "",
            target = "",
            status = "local_only",
            durationMin = 0,
            passingPct = 0,
            questionCount = 1,
        )
        val essay = QuestionEntity(
            key = "local:item#1",
            itemKey = item.key,
            remoteId = 1,
            position = 0,
            type = "essay",
            prompt = "Explain your reasoning.",
            options = "[]",
            correct = 0,
            keys = "[]",
            authoringJson = QuestionAuthoring(gradingGuide = "Teacher-only rubric").encode(),
        )

        assertThrows(IllegalArgumentException::class.java) {
            ActivityPackage.from(item, listOf(essay), rulesVersion = 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            activity().copy(questions = listOf(PackagedQuestion(1, "essay", "Prompt"))).encode()
        }
    }

    @Test
    fun localAuthoringAndAnswerKeysAreOmittedFromStudentPackage() {
        val item = ItemEntity(
            key = "local:item",
            remoteId = 0,
            kind = "activity",
            title = "Draft",
            description = "",
            instructions = "",
            target = "",
            status = "pending",
            durationMin = 0,
            passingPct = 0,
            questionCount = 1,
        )
        val question = QuestionEntity(
            key = "local:item#1",
            itemKey = item.key,
            remoteId = 1,
            position = 0,
            type = "mc",
            prompt = "Pick one.",
            options = """["A","B"]""",
            correct = 1,
            keys = """["Teacher key"]""",
            authoringJson = QuestionAuthoring(gradingGuide = "Private notes").encode(),
        )
        val json = ActivityPackage.from(item, listOf(question), 1).encode().toString(Charsets.UTF_8)

        assertTrue(json.contains("Pick one."))
        assertFalse(json.contains("Teacher key"))
        assertFalse(json.contains("Private notes"))
        assertFalse(json.contains("authoringJson"))
        assertFalse(json.contains("correct"))
    }

    private fun activity(image: PackagedImage? = null) = ActivityPackage(
        activityId = "act-test",
        title = "Plant structures",
        instructions = "Answer each question.",
        kind = "activity",
        durationMin = 10,
        rulesVersion = 1,
        questions = listOf(PackagedQuestion(1, "text", "Name this structure.", image = image)),
    )
}
