package com.mahanoriginal.lecturescribe.data.remote

import com.mahanoriginal.lecturescribe.domain.model.LanguageHint
import com.mahanoriginal.lecturescribe.domain.model.SummaryLanguage
import com.mahanoriginal.lecturescribe.domain.model.SummaryLength
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import kotlin.coroutines.coroutineContext

class GeminiSummarizeClient(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val SUMMARIZE_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"
        private const val MAX_OUTPUT_TOKENS = 65536
        private const val MAX_RETRIES = 3
    }

    suspend fun summarize(
        apiKey: String,
        courseName: String,
        sessionDateDisplay: String,
        languageHint: LanguageHint,
        summaryLanguage: SummaryLanguage,
        summaryLength: SummaryLength,
        formattedTranscript: String
    ): String = withContext(Dispatchers.IO) {
        val promptText = SummaryPromptTemplate.buildPrompt(
            courseName = courseName,
            sessionDateDisplay = sessionDateDisplay,
            languageHint = languageHint,
            summaryLanguage = summaryLanguage,
            summaryLength = summaryLength,
            formattedTranscript = formattedTranscript
        )

        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", promptText) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("maxOutputTokens", MAX_OUTPUT_TOKENS)
                put("temperature", 0.2)
            })
        }

        val responseObj = executeWithBackoff(apiKey, payload.toString())
        extractCandidateText(responseObj)
            ?: throw ApiHttpException(500, "Model returned an empty summary response.")
    }

    suspend fun testConnection(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(MissingApiKeyException())
        }
        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", "Reply with OK.") })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("maxOutputTokens", 8)
                put("temperature", 0.0)
            })
        }

        runCatching {
            val request = Request.Builder()
                .url(SUMMARIZE_URL)
                .addHeader("x-goog-api-key", apiKey.trim())
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    "Connected to Gemini API (gemini-3.5-flash-lite)."
                } else {
                    when (response.code) {
                        401, 403 -> throw InvalidApiKeyException()
                        429 -> throw QuotaExceededException(response.header("Retry-After")?.toLongOrNull() ?: 30L)
                        else -> throw ApiHttpException(response.code, extractErrorMessage(bodyStr))
                    }
                }
            }
        }
    }

    private suspend fun executeWithBackoff(apiKey: String, jsonBody: String): kotlinx.serialization.json.JsonObject {
        var attempt = 0
        var backoffMs = 5000L
        while (true) {
            coroutineContext.ensureActive()
            try {
                val request = Request.Builder()
                    .url(SUMMARIZE_URL)
                    .addHeader("x-goog-api-key", apiKey)
                    .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        return json.parseToJsonElement(bodyStr).jsonObject
                    }
                    when (response.code) {
                        401, 403 -> throw InvalidApiKeyException()
                        429 -> {
                            val retryAfterSec = response.header("Retry-After")?.toLongOrNull()
                            attempt++
                            if (attempt > MAX_RETRIES) {
                                throw QuotaExceededException(retryAfterSec ?: (backoffMs / 1000L))
                            }
                            delay((retryAfterSec?.times(1000L) ?: backoffMs).coerceIn(5000L, 60000L))
                            backoffMs = (backoffMs * 3).coerceAtMost(60000L)
                        }
                        in 500..599 -> {
                            attempt++
                            if (attempt > MAX_RETRIES) {
                                throw ApiHttpException(response.code, extractErrorMessage(bodyStr))
                            }
                            delay(backoffMs)
                            backoffMs = (backoffMs * 2).coerceAtMost(30000L)
                        }
                        else -> throw ApiHttpException(response.code, extractErrorMessage(bodyStr))
                    }
                }
            } catch (e: IOException) {
                attempt++
                if (attempt > MAX_RETRIES) {
                    throw NetworkDroppedException("Could not reach Gemini Summarize API.", e)
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(20000L)
            }
        }
    }

    private fun extractCandidateText(root: kotlinx.serialization.json.JsonObject): String? {
        val candidates = root["candidates"]?.jsonArray ?: return null
        val first = candidates.firstOrNull()?.jsonObject ?: return null
        val parts = first["content"]?.jsonObject?.get("parts")?.jsonArray ?: return null
        val sb = StringBuilder()
        parts.forEach { part ->
            part.jsonObject["text"]?.jsonPrimitive?.contentOrNull?.let { sb.append(it) }
        }
        return sb.toString().trim().ifBlank { null }
    }

    private fun extractErrorMessage(body: String): String {
        return runCatching {
            json.parseToJsonElement(body).jsonObject["error"]
                ?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                ?: body.take(240)
        }.getOrElse { body.take(240) }
    }
}
