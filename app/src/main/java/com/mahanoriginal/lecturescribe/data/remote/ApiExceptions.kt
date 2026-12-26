package com.mahanoriginal.lecturescribe.data.remote

sealed class GeminiApiException(message: String, cause: Throwable? = null) : Exception(message, cause)

class MissingApiKeyException :
    GeminiApiException("No Gemini API key configured. Add your API key in Settings.")

class InvalidApiKeyException(detail: String? = null) :
    GeminiApiException(
        detail?.takeIf { it.isNotBlank() }
            ?: "API key was rejected (401/403). Verify your Gemini API key in Settings."
    )

class QuotaExceededException(val retryAfterSeconds: Long) :
    GeminiApiException(
        "Rate limit or daily quota reached (HTTP 429). Retry in ~${retryAfterSeconds}s. " +
            "Free-tier daily quotas reset at midnight Pacific Time."
    )

class ApiHttpException(val code: Int, detail: String) :
    GeminiApiException("API request failed (HTTP $code): $detail")

class NetworkDroppedException(detail: String, cause: Throwable? = null) :
    GeminiApiException("Network connection interrupted: $detail", cause)
