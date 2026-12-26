package com.mahanoriginal.lecturescribe.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.coroutineContext

data class UploadedGeminiFile(
    val name: String,
    val uri: String,
    val mimeType: String
)

class GeminiFilesClient(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val UPLOAD_ENDPOINT = "https://generativelanguage.googleapis.com/upload/v1beta/files"
        private const val FILES_BASE = "https://generativelanguage.googleapis.com/v1beta"
        private const val CHUNK_SIZE_BYTES = 4 * 1024 * 1024 // 4 MB chunks for smooth progress + resume
        private const val MAX_CHUNK_RETRIES = 4
        private const val MAX_POLL_ATTEMPTS = 90 // ~4.5 minutes max wait for ACTIVE
    }

    suspend fun uploadFileResumable(
        apiKey: String,
        file: File,
        mimeType: String,
        displayName: String,
        onProgress: suspend (bytesSent: Long, totalBytes: Long) -> Unit
    ): UploadedGeminiFile = withContext(Dispatchers.IO) {
        val totalBytes = file.length()
        require(totalBytes > 0L) { "Cannot upload empty audio file." }

        val uploadUrl = startResumableSession(apiKey, totalBytes, mimeType, displayName)
        var offset = 0L
        var finalizeBody: String? = null

        RandomAccessFile(file, "r").use { raf ->
            while (offset < totalBytes) {
                coroutineContext.ensureActive()
                val remaining = totalBytes - offset
                val chunkLen = minOf(CHUNK_SIZE_BYTES.toLong(), remaining).toInt()
                val isFinalChunk = (offset + chunkLen) >= totalBytes
                val buffer = ByteArray(chunkLen)
                raf.seek(offset)
                raf.readFully(buffer)

                var attempt = 0
                var chunkSucceeded = false
                while (!chunkSucceeded) {
                    coroutineContext.ensureActive()
                    try {
                        val command = if (isFinalChunk) "upload, finalize" else "upload"
                        val request = Request.Builder()
                            .url(uploadUrl)
                            .addHeader("X-Goog-Upload-Offset", offset.toString())
                            .addHeader("X-Goog-Upload-Command", command)
                            .post(buffer.toRequestBody(mimeType.toMediaType()))
                            .build()

                        httpClient.newCall(request).execute().use { response ->
                            val bodyStr = response.body?.string().orEmpty()
                            if (response.isSuccessful) {
                                offset += chunkLen
                                onProgress(offset, totalBytes)
                                if (isFinalChunk) {
                                    finalizeBody = bodyStr
                                }
                                chunkSucceeded = true
                            } else {
                                handleHttpError(response.code, response.header("Retry-After"), bodyStr)
                            }
                        }
                    } catch (e: IOException) {
                        attempt++
                        if (attempt >= MAX_CHUNK_RETRIES) {
                            throw NetworkDroppedException(
                                "Upload interrupted after $attempt retries at ${offset / (1024 * 1024)} MB.",
                                e
                            )
                        }
                        delay(2000L * attempt)
                        val confirmedOffset = queryUploadedOffset(uploadUrl)
                        if (confirmedOffset != null && confirmedOffset in 0..totalBytes) {
                            offset = confirmedOffset
                            onProgress(offset, totalBytes)
                            break // Re-slice from server-confirmed offset
                        }
                    }
                }
            }
        }

        val parsed = parseUploadedFile(finalizeBody.orEmpty(), mimeType)
        waitUntilActive(apiKey, parsed.name)
        parsed
    }

    private fun startResumableSession(
        apiKey: String,
        totalBytes: Long,
        mimeType: String,
        displayName: String
    ): String {
        val safeName = displayName.replace("\"", "").take(120)
        val metadataJson = "{\"file\":{\"display_name\":\"$safeName\"}}"
        val request = Request.Builder()
            .url(UPLOAD_ENDPOINT)
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("X-Goog-Upload-Protocol", "resumable")
            .addHeader("X-Goog-Upload-Command", "start")
            .addHeader("X-Goog-Upload-Header-Content-Length", totalBytes.toString())
            .addHeader("X-Goog-Upload-Header-Content-Type", mimeType)
            .post(metadataJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                handleHttpError(response.code, response.header("Retry-After"), bodyStr)
            }
            return response.header("X-Goog-Upload-URL")
                ?: throw ApiHttpException(response.code, "Missing X-Goog-Upload-URL in Files API response.")
        }
    }

    private fun queryUploadedOffset(uploadUrl: String): Long? {
        return try {
            val request = Request.Builder()
                .url(uploadUrl)
                .addHeader("X-Goog-Upload-Command", "query")
                .post(ByteArray(0).toRequestBody(null))
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    response.header("X-Goog-Upload-Size-Received")?.toLongOrNull()
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun waitUntilActive(apiKey: String, fileName: String) {
        val normalized = if (fileName.startsWith("files/")) fileName else "files/$fileName"
        repeat(MAX_POLL_ATTEMPTS) {
            coroutineContext.ensureActive()
            val request = Request.Builder()
                .url("$FILES_BASE/$normalized")
                .addHeader("x-goog-api-key", apiKey)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    handleHttpError(response.code, response.header("Retry-After"), bodyStr)
                }
                val root = json.parseToJsonElement(bodyStr).jsonObject
                val state = root["state"]?.jsonPrimitive?.content ?: "ACTIVE"
                when (state.uppercase()) {
                    "ACTIVE" -> return
                    "FAILED" -> throw ApiHttpException(500, "Gemini Files API failed to process the uploaded audio.")
                    else -> delay(3000L)
                }
            }
        }
        throw ApiHttpException(504, "Timed out waiting for uploaded file to become ACTIVE.")
    }

    private fun parseUploadedFile(responseBody: String, fallbackMime: String): UploadedGeminiFile {
        val root = json.parseToJsonElement(responseBody).jsonObject
        val fileObj = root["file"]?.jsonObject ?: root
        val name = fileObj["name"]?.jsonPrimitive?.content
            ?: throw ApiHttpException(500, "Files API response missing file.name")
        val uri = fileObj["uri"]?.jsonPrimitive?.content
            ?: throw ApiHttpException(500, "Files API response missing file.uri")
        val mime = fileObj["mimeType"]?.jsonPrimitive?.content ?: fallbackMime
        return UploadedGeminiFile(name = name, uri = uri, mimeType = mime)
    }

    private fun handleHttpError(code: Int, retryAfterHeader: String?, body: String): Nothing {
        when (code) {
            401, 403 -> throw InvalidApiKeyException()
            429 -> {
                val retryAfter = retryAfterHeader?.toLongOrNull()?.coerceAtLeast(5L) ?: 30L
                throw QuotaExceededException(retryAfter)
            }
            else -> {
                val msg = extractErrorMessage(body).ifBlank { "Unexpected server response." }
                throw ApiHttpException(code, msg)
            }
        }
    }

    private fun extractErrorMessage(body: String): String {
        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: body.take(240)
        }.getOrElse { body.take(240) }
    }
}
