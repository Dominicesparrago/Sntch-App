package com.sntch.app.data

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AiGatewayTest {

    private val transport = FakeTransport()
    private val pauses = mutableListOf<Long>()
    private val client = AiGatewayClient(
        config = AiGatewayConfig("https://ai.example.test/", "session-token", maxAttempts = 2),
        transport = transport,
        pause = { pauses += it },
    )

    @Test
    fun requestCarriesOnlyASessionTokenAndTheDocumentedSchema() = runBlocking {
        transport.response = AiHttpResponse(200, successBody())

        client.generate(request())

        val sent = transport.lastRequest!!
        assertEquals("https://ai.example.test/v1/generate", sent.url)
        assertEquals("Bearer session-token", sent.headers["Authorization"])
        assertEquals("application/json; charset=utf-8", sent.headers["Content-Type"])
        val body = JSONObject(sent.body)
        assertEquals(1, body.getInt("version"))
        assertEquals("activity_questions", body.getString("task"))
        assertEquals("questions", body.getString("responseFormat"))
        assertEquals(3, body.getJSONObject("options").getInt("count"))
        assertEquals("multiple_choice", body.getJSONObject("options").getJSONArray("questionTypes").getString(0))
        assertEquals("Water cycle", body.getJSONObject("attachment").getString("name"))
        assertTrue(!sent.body.contains("apiKey") && !sent.body.contains("api_key"))
    }

    @Test
    fun parsesValidatedQuestionsAndRemainingQuota() = runBlocking {
        transport.response = AiHttpResponse(200, successBody())

        val result = client.generate(request())

        assertEquals("req-1", result.requestId)
        assertEquals(2, result.questions.size)
        assertEquals("B", result.questions[0].answer)
        assertEquals(listOf("Condensation", "Evaporation"), result.questions[0].options)
        assertEquals(2, result.questions[0].points)
        assertEquals("true", result.questions[1].answer)
        assertEquals(17, result.remaining)
    }

    @Test
    fun rejectsAnswersOutsideTheOptions() = runBlocking {
        transport.response = AiHttpResponse(
            200,
            JSONObject(successBody()).put(
                "questions",
                JSONArray().put(
                    JSONObject()
                        .put("prompt", "Which process forms clouds?")
                        .put("type", "multiple_choice")
                        .put("options", JSONArray(listOf("A", "B")))
                        .put("answer", "F")
                        .put("points", 1),
                ),
            ).toString(),
        )
        val failure = runCatching { client.generate(request()) }.exceptionOrNull()
        assertTrue(failure is AiGatewayException.InvalidResponse)
    }

    @Test
    fun rejectsADuplicateQuestion() = runBlocking {
        val question = JSONObject()
            .put("prompt", "Which process forms clouds?")
            .put("type", "short_answer")
            .put("answer", "Condensation")
            .put("points", 1)
        transport.response = AiHttpResponse(
            200,
            JSONObject(successBody()).put("questions", JSONArray().put(question).put(question)).toString(),
        )
        val failure = runCatching { client.generate(request()) }.exceptionOrNull()
        assertTrue(failure is AiGatewayException.InvalidResponse)
    }

    @Test
    fun unauthorizedIsNotRetried() = runBlocking {
        transport.response = AiHttpResponse(401, "{\"message\":\"expired\"}")
        val failure = runCatching { client.generate(request()) }.exceptionOrNull()
        assertTrue(failure is AiGatewayException.Unauthorized)
        assertEquals(1, transport.calls)
        assertTrue(pauses.isEmpty())
    }

    @Test
    fun aTemporaryServerFailureIsRetriedOnceThenSucceeds() = runBlocking {
        transport.responses += AiHttpResponse(503, "")
        transport.response = AiHttpResponse(200, successBody())

        val result = client.generate(request())

        assertEquals(2, transport.calls)
        assertEquals(2, result.questions.size)
        assertEquals(listOf(500L), pauses)
    }

    @Test
    fun rateLimitKeepsTheRetryAfterHint() = runBlocking {
        transport.response = AiHttpResponse(429, "", retryAfterSeconds = 30)
        val failure = runCatching { client.generate(request()) }.exceptionOrNull()
        assertTrue(failure is AiGatewayException.RateLimited)
        assertEquals(30L, (failure as AiGatewayException.RateLimited).retryAfterSeconds)
        assertEquals(1, transport.calls)
    }

    @Test
    fun rejectedRequestSurfacesTheGatewayMessage() = runBlocking {
        transport.response = AiHttpResponse(400, "{\"message\":\"prompt too broad\"}")
        val failure = runCatching { client.generate(request()) }.exceptionOrNull()
        assertTrue(failure is AiGatewayException.Rejected)
        assertEquals("prompt too broad", failure?.message)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAnInvalidLocalRequestBeforeSending() {
        runBlocking { client.generate(request().copy(prompt = "x")) }
        assertTrue(transport.calls == 0)
    }

    @Test
    fun cancellationStopsBeforeAnyHttpCall() = runBlocking {
        val scope = CoroutineScope(Job())
        scope.cancel()
        val failure = runCatching {
            withContext(scope.coroutineContext) { client.generate(request()) }
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(0, transport.calls)
        assertNull(transport.lastRequest)
    }

    private fun request() = AiGenerationRequest(
        prompt = "Create questions on the water cycle for Grade 9.",
        questionTypes = listOf("multiple_choice", "true_false"),
        count = 3,
        difficulty = "medium",
        language = "english",
        instructions = "Use Philippine examples.",
        attachment = AiAttachment("Water cycle", "text/plain", "Evaporation and condensation notes."),
    )

    private fun successBody(): String = JSONObject()
        .put("requestId", "req-1")
        .put("remaining", 17)
        .put(
            "questions",
            JSONArray()
                .put(
                    JSONObject()
                        .put("prompt", "Which process forms clouds?")
                        .put("type", "multiple_choice")
                        .put("options", JSONArray(listOf("Condensation", "Evaporation")))
                        .put("answer", "B")
                        .put("points", 2)
                        .put("explanation", "Condensation forms droplets."),
                )
                .put(
                    JSONObject()
                        .put("prompt", "Evaporation needs heat.")
                        .put("type", "true_false")
                        .put("options", JSONArray())
                        .put("answer", "true")
                        .put("points", 1),
                ),
        )
        .toString()

    private class FakeTransport : AiHttpTransport {
        var response = AiHttpResponse(200, "{}")
        val responses = mutableListOf<AiHttpResponse>()
        var calls = 0
        var lastRequest: AiHttpRequest? = null

        override fun post(request: AiHttpRequest): AiHttpResponse {
            calls++
            lastRequest = request
            return if (responses.isNotEmpty()) responses.removeAt(0) else response
        }
    }
}
