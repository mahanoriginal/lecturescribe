package com.mahanoriginal.lecturescribe.data.remote

import android.util.Base64
import com.mahanoriginal.lecturescribe.domain.model.LanguageHint
import com.mahanoriginal.lecturescribe.domain.model.WordAnnotation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

data class TranscriptionResult(
    val transcript: String,
    val words: List<WordAnnotation>
)

class GeminiTranscribeClient(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val INTERACTIONS_URL = "https://generativelanguage.googleapis.com/v1beta/interactions"
        private const val MODEL_TRANSCRIBE = "gemini-transcribe-1"
        const val INLINE_MAX_BYTES = 15L * 1024L * 1024L // 15 MB
        const val BACKGROUND_THRESHOLD_MS = 20L * 60L * 1000L // 20 minutes
        const val DIARIZATION_MAX_MS = 15L * 60L * 1000L // 15 minutes
        private const val MAX_CUSTOM_VOCAB = 1000
        private const val MAX_429_RETRIES = 3
    }

    suspend fun transcribe(
        apiKey: String,
        fileUri: String?,
        inlineFile: File?,
        mimeType: String,
        durationMs: Long,
        languageHint: LanguageHint,
        customVocabulary: List<String>,
        onInteractionCreated: suspend (interactionId: String) -> Unit,
        onPollingProgress: suspend (elapsedSeconds: Int) -> Unit
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        val useBackground = durationMs > BACKGROUND_THRESHOLD_MS

        val inputItem = buildJsonObject {
            put("type", "audio")
            if (fileUri != null) {
                put("uri", fileUri)
            } else {
                val bytes = requireNotNull(inlineFile) { "Either fileUri or inlineFile must be provided." }.readBytes()
                val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                put("data", encoded)
            }
            put("mime_type", mimeType)
        }

        val transcriptionConfig = buildJsonObject {
            put("mode", buildJsonObject {
                put("type", "verbatim")
                put("timestamp_granularities", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("word")) })
            })
            languageHint.codes?.let { codes ->
                put("language_codes", buildJsonArray {
                    codes.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                })
            }
            val cleanedVocab = customVocabulary
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_CUSTOM_VOCAB)
            if (cleanedVocab.isNotEmpty()) {
                put("custom_vocabulary", buildJsonArray {
                    cleanedVocab.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                })
            }
            // Note: Speaker diarization only works on recordings <= 15 minutes;
            // we intentionally do NOT request diarization on longer lectures.
        }

        val payload = buildJsonObject {
            put("model", MODEL_TRANSCRIBE)
            put("input", buildJsonArray { add(inputItem) })
            put("generation_config", buildJsonObject {
                put("transcription_config", transcriptionConfig)
            })
            if (useBackground) {
                put("background", true)
            }
        }

        val responseJson = executeWithBackoff {
            val request = Request.Builder()
                .url(INTERACTIONS_URL)
                .addHeader("x-goog-api-key", apiKey)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(request).execute()
        }

        val status = responseJson["status"]?.jsonPrimitive?.contentOrNull?.lowercase()
        val interactionId = responseJson["id"]?.jsonPrimitive?.contentOrNull

        if (useBackground || status == "in_progress" || status == "pending" || status == "running") {
            val id = interactionId
                ?: throw ApiHttpException(500, "Background transcription started without an interaction ID.")
            onInteractionCreated(id)
            pollInteraction(apiKey, id, onPollingProgress)
        } else {
            parseTranscriptionResponse(responseJson)
        }
    }

    suspend fun pollInteraction(
        apiKey: String,
        interactionId: String,
        onPollingProgress: suspend (elapsedSeconds: Int) -> Unit
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        var pollIntervalMs = 5000L

        while (true) {
            coroutineContext.ensureActive()
            val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).toInt()
            onPollingProgress(elapsedSec)

            val responseJson = executeWithBackoff {
                val request = Request.Builder()
                    .url("$INTERACTIONS_URL/$interactionId")
                    .addHeader("x-goog-api-key", apiKey)
                    .get()
                    .build()
                httpClient.newCall(request).execute()
            }

            val status = responseJson["status"]?.jsonPrimitive?.contentOrNull?.lowercase()
            when (status) {
                "completed", "succeeded", "done" -> return@withContext parseTranscriptionResponse(responseJson)
                "failed", "error", "cancelled" -> {
                    val errMsg = responseJson["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                        ?: "Transcription job ended with status: $status"
                    throw ApiHttpException(500, errMsg)
                }
                else -> {
                    delay(pollIntervalMs)
                    pollIntervalMs = (pollIntervalMs + 2000L).coerceAtMost(15000L)
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        throw ApiHttpException(500, "Polling terminated unexpectedly.")
    }

    private suspend fun executeWithBackoff(block: () -> okhttp3.Response): JsonObject {
        var attempt = 0
        var backoffMs = 5000L
        while (true) {
            coroutineContext.ensureActive()
            try {
                block().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        return json.parseToJsonElement(bodyStr).jsonObject
                    }
                    when (response.code) {
                        401, 403 -> throw InvalidApiKeyException()
                        429 -> {
                            val retryAfterSec = response.header("Retry-After")?.toLongOrNull()
                            attempt++
                            if (attempt > MAX_429_RETRIES) {
                                throw QuotaExceededException(retryAfterSec ?: (backoffMs / 1000L))
                            }
                            val waitMs = (retryAfterSec?.times(1000L) ?: backoffMs).coerceIn(5000L, 60000L)
                            delay(waitMs)
                            backoffMs = (backoffMs * 3).coerceAtMost(60000L)
                        }
                        in 500..599 -> {
                            attempt++
                            if (attempt > MAX_429_RETRIES) {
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
                if (attempt > MAX_429_RETRIES) {
                    throw NetworkDroppedException("Could not reach Gemini Transcribe API.", e)
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(20000L)
            }
        }
    }

    internal fun parseTranscriptionResponse(root: JsonObject): TranscriptionResult {
        val outputText = root["output_text"]?.jsonPrimitive?.contentOrNull
            ?: extractTextFromOutputs(root["outputs"]?.jsonArray)
            ?: findTextRecursive(root)
            ?: ""

        // UTF-8 byte array for safe slicing of Persian/multi-byte characters!
        val utf8Bytes = outputText.toByteArray(Charsets.UTF_8)

        val rawAnnotations = findWordAnnotationsArray(root)
        val words = rawAnnotations?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val startIdx = obj["start_index"]?.jsonPrimitive?.intOrNull
            val endIdx = obj["end_index"]?.jsonPrimitive?.intOrNull
            val directText = obj["text"]?.jsonPrimitive?.contentOrNull
            val resolvedText = when {
                !directText.isNullOrEmpty() -> directText
                startIdx != null && endIdx != null && startIdx >= 0 && endIdx <= utf8Bytes.size && startIdx < endIdx ->
                    utf8Bytes.copyOfRange(startIdx, endIdx).toString(Charsets.UTF_8)
                else -> ""
            }
            if (resolvedText.isEmpty()) return@mapNotNull null
            WordAnnotation(
                text = resolvedText,
                speaker = obj["speaker"]?.jsonPrimitive?.contentOrNull,
                languageCode = obj["language_code"]?.jsonPrimitive?.contentOrNull,
                startSeconds = parseOffsetSeconds(obj["start_offset"]?.jsonPrimitive?.contentOrNull),
                endSeconds = parseOffsetSeconds(obj["end_offset"]?.jsonPrimitive?.contentOrNull),
                startByteIndex = startIdx,
                endByteIndex = endIdx
            )
        } ?: emptyList()

        val finalTranscript = outputText.ifBlank {
            words.joinToString(" ") { it.text }
        }
        if (finalTranscript.isBlank()) {
            throw ApiHttpException(502, "Transcription returned empty text. Response keys: " + root.keys.joinToString(", "))
        }
        return TranscriptionResult(transcript = finalTranscript, words = words)
    }

    private fun extractTextFromOutputs(outputs: JsonArray?): String? {
        if (outputs == null) return null
        val sb = StringBuilder()
        for (item in outputs) {
            val obj = item as? JsonObject ?: continue
            val t = obj["text"]?.jsonPrimitive?.contentOrNull
                ?: obj["output_text"]?.jsonPrimitive?.contentOrNull
            if (!t.isNullOrBlank()) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append(t)
            }
        }
        return sb.toString().ifBlank { null }
    }

    private fun findTextRecursive(element: kotlinx.serialization.json.JsonElement): String? {
        when (element) {
            is JsonObject -> {
                element["output_text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
                // content objects: {"type":"text","text":"..."} or {"text": "..."}
                val type = element["type"]?.jsonPrimitive?.contentOrNull
                if (type == null || type == "text" || type == "output_text") {
                    element["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
                }
                for ((_, v) in element) {
                    findTextRecursive(v)?.let { return it }
                }
            }
            is JsonArray -> {
                val parts = element.mapNotNull { findTextRecursive(it) }
                if (parts.isNotEmpty()) return parts.joinToString("\n")
            }
            else -> {}
        }
        return null
    }

    private fun findWordAnnotationsArray(root: JsonObject): JsonArray? {
        root["word_info"]?.jsonArray?.let { return it }
        root["annotations"]?.jsonArray?.let { return it }
        root["word_annotations"]?.jsonArray?.let { return it }
        root["words"]?.jsonArray?.let { return it }
        root["outputs"]?.jsonArray?.forEach { out ->
            val obj = out as? JsonObject ?: return@forEach
            obj["word_info"]?.jsonArray?.let { return it }
            obj["annotations"]?.jsonArray?.let { return it }
            obj["word_annotations"]?.jsonArray?.let { return it }
            obj["words"]?.jsonArray?.let { return it }
        }
        return findAnnotationsRecursive(root)
    }

    private fun findAnnotationsRecursive(element: kotlinx.serialization.json.JsonElement): JsonArray? {
        when (element) {
            is JsonObject -> {
                for (key in listOf("word_info", "annotations", "word_annotations")) {
                    element[key]?.jsonArray?.let { if (it.isNotEmpty()) return it }
                }
                for ((_, v) in element) {
                    findAnnotationsRecursive(v)?.let { return it }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findAnnotationsRecursive(item)?.let { return it }
                }
            }
            else -> {}
        }
        return null
    }

    private fun parseOffsetSeconds(offset: String?): Double {
        if (offset.isNullOrBlank()) return 0.0
        val cleaned = offset.trim().removeSuffix("s")
        return cleaned.toDoubleOrNull() ?: 0.0
    }

    private fun extractErrorMessage(body: String): String {
        return runCatching {
            json.parseToJsonElement(body).jsonObject["error"]
                ?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                ?: body.take(240)
        }.getOrElse { body.take(240) }
    }
}
