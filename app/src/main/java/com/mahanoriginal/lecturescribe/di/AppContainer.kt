package com.mahanoriginal.lecturescribe.di

import android.content.Context
import com.mahanoriginal.lecturescribe.data.local.SecureKeyStore
import com.mahanoriginal.lecturescribe.data.local.SettingsDataStore
import com.mahanoriginal.lecturescribe.data.local.db.LectureScribeDatabase
import com.mahanoriginal.lecturescribe.data.remote.GeminiFilesClient
import com.mahanoriginal.lecturescribe.data.remote.GeminiSummarizeClient
import com.mahanoriginal.lecturescribe.data.remote.GeminiTranscribeClient
import com.mahanoriginal.lecturescribe.data.repository.SessionRepository
import com.mahanoriginal.lecturescribe.export.SessionExporter
import com.mahanoriginal.lecturescribe.media.AudioPreprocessor
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    // Strict HTTPS-only OkHttpClient with generous timeouts for large uploads and long requests.
    // Never attaches a logging interceptor so API keys are never written to logs.
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val database: LectureScribeDatabase by lazy { LectureScribeDatabase.build(appContext) }
    val secureKeyStore: SecureKeyStore by lazy { SecureKeyStore(appContext) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext) }

    val filesClient: GeminiFilesClient by lazy { GeminiFilesClient(httpClient, json) }
    val transcribeClient: GeminiTranscribeClient by lazy { GeminiTranscribeClient(httpClient, json) }
    val summarizeClient: GeminiSummarizeClient by lazy { GeminiSummarizeClient(httpClient, json) }

    val audioPreprocessor: AudioPreprocessor by lazy { AudioPreprocessor(appContext) }
    val sessionExporter: SessionExporter by lazy { SessionExporter(appContext) }

    val sessionRepository: SessionRepository by lazy {
        SessionRepository(
            courseDao = database.courseDao(),
            sessionDao = database.sessionDao(),
            flashcardStateDao = database.flashcardStateDao(),
            json = json
        )
    }
}
