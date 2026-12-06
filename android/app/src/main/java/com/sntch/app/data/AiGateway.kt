package com.sntch.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * Validated client for the SNTCH AI activity gateway.
 *
 * The gateway is developer-operated and no endpoint or credential ships in the
 * APK. A build without a configured gateway keeps the assistant unavailable
 * rather than pretending to generate. Authentication is a short-lived session
 * token supplied at runtime; no provider API key is ever embedded here.
 *
 * Wire contract: docs/AI_GATEWAY_CONTRACT.md.
 */
class AiGatewayConfig(
    endpoint: String,
    val sessionToken: String,
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 60_000,
    val maxAttempts: Int = 2,
) {
    val endpoint: String = endpoint.trim().trimEnd('/')

    init {
        require(this.endpoint.matches(Regex("https://[^\\s]+"))) { "AI gateway must use HTTPS." }
        require(sessionToken.isNotBlank()) { "A gateway session token is required." }
        require(connectTimeoutMs in 1_000..30_000) { "Invalid connect timeout." }
        require(readTimeoutMs in 5_000..120_000) { "Invalid read timeout." }
        require(maxAttempts in 1..3) { "At most three attempts are allowed." }
    }
}

data class AiAttachment(
    /** Display name only; the gateway never receives a local path. */
    val name: String,
    /** text/plain or text/markdown after on-device extraction. */
    val mimeType: String,
    val text: String,
)

data class AiGenerationRequest(
    val prompt: String,
    val questionTypes: List<String>,
    val count: Int,
    val difficulty: String,
    val language: String,
    val instructions: String = "",
    val attachment: AiAttachment? = null,
) {
    fun validated(): AiGenerationRequest {
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.length in 3..4_000) { "Describe the activity in 3 to 4000 characters." }
        require(questionTypes.isNotEmpty() && questionTypes.all { it in QUESTION_TYPES }) {
            "Choose supported question types."
        }
        require(count in 1..20) { "Generate between 1 and 20 questions." }
        require(difficulty in DIFFICULTIES) { "Choose easy, medium or hard." }
        require(language in LANGUAGES) { "Choose English, Filipino or Taglish." }
        require(instructions.length <= 1_000) { "Instructions are limited to 1000 characters." }
        attachment?.let {
            require(it.mimeType in ATTACHMENT_TYPES) { "Attach plain text or Markdown only." }
            require(it.text.isNotBlank() && it.text.length <= 40_000) {
                "Attached text must be 1 to 40000 characters."
            }
            require(it.name.length <= 120) { "Attachment name is too long." }
        }
        return copy(prompt = cleanPrompt, instructions = instructions.trim())
    }

    companion object {
        val QUESTION_TYPES = setOf("multiple_choice", "true_false", "short_answer", "essay")
        val DIFFICULTIES = setOf("easy", "medium", "hard")
        val LANGUAGES = setOf("english", "filipino", "taglish")
        val ATTACHMENT_TYPES = setOf("text/plain", "text/markdown")
    }
}

data class AiQuestion(
    val prompt: String,
    /** multiple_choice | true_false | short_answer | essay */
    val type: String,
    val options: List<String>,
    val answer: String,
    val points: Int,
    val explanation: String,
)

data class AiGenerationResult(
    val requestId: String,
    val questions: List<AiQuestion>,
    /** Optional remaining daily quota reported by the gateway. */
    val remaining: Int?,
)

sealed class AiGatewayException(message: String) : Exception(message) {
    class Rejected(message: String) : AiGatewayException(message)
    class Unauthorized : AiGatewayException("The AI session expired. Sign in again.")
    class RateLimited(val retryAfterSeconds: Long?) :
        AiGatewayException("The AI assistant is temporarily rate limited.")

    class Unavailable : AiGatewayException("The AI gateway is unavailable. Try again later.")
    class InvalidResponse(message: String) : AiGatewayException(message)
    class Offline : AiGatewayException("No internet path is available for the AI assistant.")
}

/** Small seam so the HTTP behavior can be contract-tested without a provider. */
interface AiHttpTransport {
    fun post(request: AiHttpRequest): AiHttpResponse
}

data class AiHttpRequest(
    val url: String,
    val headers: Map<String, String>,
    val body: String,
    val connectTimeoutMs: Int,
    val readTimeoutMs: Int,
)

data class AiHttpResponse(val code: Int, val body: String, val retryAfterSeconds: Long? = null)

class UrlConnectionAiTransport : AiHttpTransport {
    override fun post(request: AiHttpRequest): AiHttpResponse {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = request.connectTimeoutMs
            connection.readTimeout = request.readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            request.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            val payload = request.body.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(payload.size)
            connection.outputStream.use { it.write(payload) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val retryAfter = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
            AiHttpResponse(code, body, retryAfter)
        } finally {
            connection.disconnect()
        }
    }
}

class AiGatewayClient(
    private val config: AiGatewayConfig,
    private val transport: AiHttpTransport = UrlConnectionAiTransport(),
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun generate(request: AiGenerationRequest): AiGenerationResult {
        val payload = request.validated()
        val body = buildRequest(payload)
        var attempt = 0
        var lastNetworkFailure: IOException? = null
        while (attempt < config.maxAttempts) {
            coroutineContext.ensureActive()
            attempt++
            val response = try {
                withContext(Dispatchers.IO) {
                    transport.post(
                        AiHttpRequest(
                            url = "${config.endpoint}/v1/generate",
                            headers = mapOf(
                                "Content-Type" to "application/json; charset=utf-8",
                                "Accept" to "application/json",
                                "Authorization" to "Bearer ${config.sessionToken}",
                            ),
                            body = body,
                            connectTimeoutMs = config.connectTimeoutMs,
                            readTimeoutMs = config.readTimeoutMs,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                lastNetworkFailure = failure
                if (attempt < config.maxAttempts) {
                    pause(500L * attempt)
                    continue
                }
                throw AiGatewayException.Offline()
            }
            when {
                response.code in 200..299 -> return parse(response.body, payload.count)
                response.code == 401 || response.code == 403 -> throw AiGatewayException.Unauthorized()
                response.code == 429 -> throw AiGatewayException.RateLimited(response.retryAfterSeconds)
                response.code in 500..599 -> {
                    if (attempt < config.maxAttempts) {
                        pause(500L * attempt)
                        continue
                    }
                    throw AiGatewayException.Unavailable()
                }
                response.code in 400..499 -> throw AiGatewayException.Rejected(
                    gatewayMessage(response.body) ?: "The gateway rejected this request.",
                )
                else -> throw AiGatewayException.Unavailable()
            }
        }
        throw if (lastNetworkFailure != null) AiGatewayException.Offline() else AiGatewayException.Unavailable()
    }

    internal fun buildRequest(request: AiGenerationRequest): String = JSONObject()
        .put("version", 1)
        .put("task", "activity_questions")
        .put("prompt", request.prompt)
        .put("instructions", request.instructions)
        .put(
            "options",
            JSONObject()
                .put("count", request.count)
                .put("difficulty", request.difficulty)
                .put("language", request.language)
                .put("questionTypes", JSONArray(request.questionTypes)),
        )
        .put(
            "attachment",
            request.attachment?.let {
                JSONObject().put("name", it.name).put("mimeType", it.mimeType).put("text", it.text)
            } ?: JSONObject.NULL,
        )
        .put("responseFormat", "questions")
        .toString()

    internal fun parse(body: String, requested: Int): AiGenerationResult {
        val root = try {
            JSONObject(body)
        } catch (_: Exception) {
            throw AiGatewayException.InvalidResponse("The gateway returned malformed JSON.")
        }
        val questionsJson = root.optJSONArray("questions")
            ?: throw AiGatewayException.InvalidResponse("The gateway returned no questions.")
        if (questionsJson.length() !in 1..(requested + 5)) {
            throw AiGatewayException.InvalidResponse("The gateway returned an unexpected number of questions.")
        }
        val seen = mutableSetOf<String>()
        val questions = (0 until questionsJson.length()).map { index ->
            val item = questionsJson.optJSONObject(index)
                ?: throw AiGatewayException.InvalidResponse("Question ${index + 1} is malformed.")
            val prompt = item.optString("prompt").trim()
            if (prompt.length !in 5..1_000) {
                throw AiGatewayException.InvalidResponse("Question ${index + 1} has an invalid prompt.")
            }
            if (!seen.add(prompt.lowercase())) {
                throw AiGatewayException.InvalidResponse("The gateway returned a duplicate question.")
            }
            val type = item.optString("type")
            if (type !in AiGenerationRequest.QUESTION_TYPES) {
                throw AiGatewayException.InvalidResponse("Question ${index + 1} has an unsupported type.")
            }
            val options = item.optJSONArray("options")?.let { array ->
                (0 until array.length()).map { array.optString(it).trim() }
            }.orEmpty()
            if (type == "multiple_choice") {
                if (options.size !in 2..8 || options.any { it.isBlank() } || options.distinct().size != options.size) {
                    throw AiGatewayException.InvalidResponse("Question ${index + 1} has invalid options.")
                }
            }
            val answer = item.optString("answer").trim()
            if (answer.isBlank()) {
                throw AiGatewayException.InvalidResponse("Question ${index + 1} has no proposed answer.")
            }
            if (type == "multiple_choice") {
                val letter = answer.trim().uppercase()
                val position = when {
                    letter.length == 1 && letter[0] in 'A'..'H' -> letter[0] - 'A'
                    else -> answer.toIntOrNull()?.minus(1) ?: -1
                }
                if (position !in options.indices) {
                    throw AiGatewayException.InvalidResponse("Question ${index + 1} has an answer outside its options.")
                }
            }
            if (type == "true_false" && answer.lowercase() !in setOf("true", "false")) {
                throw AiGatewayException.InvalidResponse("Question ${index + 1} has an invalid true/false answer.")
            }
            val points = item.optInt("points", 1)
            if (points !in 1..100) {
                throw AiGatewayException.InvalidResponse("Question ${index + 1} has invalid points.")
            }
            AiQuestion(
                prompt = prompt,
                type = type,
                options = options,
                answer = answer,
                points = points,
                explanation = item.optString("explanation").trim().take(1_000),
            )
        }
        val requestId = root.optString("requestId").trim()
        if (requestId.isBlank() || requestId.length > 120) {
            throw AiGatewayException.InvalidResponse("The gateway returned no request identifier.")
        }
        val remaining = if (root.has("remaining")) root.optInt("remaining") else null
        return AiGenerationResult(requestId, questions, remaining)
    }

    private fun gatewayMessage(body: String): String? = runCatching {
        JSONObject(body).optString("message").trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
}
