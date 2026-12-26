package com.mahanoriginal.lecturescribe.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mahanoriginal.lecturescribe.LectureScribeApp
import com.mahanoriginal.lecturescribe.MainActivity
import com.mahanoriginal.lecturescribe.R
import com.mahanoriginal.lecturescribe.data.remote.GeminiApiException
import com.mahanoriginal.lecturescribe.data.remote.GeminiTranscribeClient
import com.mahanoriginal.lecturescribe.data.remote.MissingApiKeyException
import com.mahanoriginal.lecturescribe.data.remote.StudyContentParser
import com.mahanoriginal.lecturescribe.domain.model.ActiveProgress
import com.mahanoriginal.lecturescribe.domain.model.LanguageHint
import com.mahanoriginal.lecturescribe.domain.model.SessionStatus
import com.mahanoriginal.lecturescribe.util.FormatUtils
import com.mahanoriginal.lecturescribe.util.JalaliDateUtils
import com.mahanoriginal.lecturescribe.util.TranscriptParagraphBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class TranscriptionForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var currentJob: Job? = null
    private var activeSessionId: Long = -1L

    private val container by lazy { (application as LectureScribeApp).container }
    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val targetId = intent.getLongExtra(EXTRA_SESSION_ID, activeSessionId)
                cancelCurrentSession(targetId)
                return START_NOT_STICKY
            }
            ACTION_START_SESSION -> {
                val sessionId = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
                if (sessionId <= 0L) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat(buildNotification(sessionId, "Starting lecture processing…", null))
                launchPipeline(sessionId)
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun launchPipeline(sessionId: Long) {
        currentJob?.cancel()
        activeSessionId = sessionId

        currentJob = serviceScope.launch {
            var tempAudioFile: File? = null
            try {
                val apiKey = container.secureKeyStore.getApiKey()
                    ?: throw MissingApiKeyException()

                val data = container.sessionRepository.getSessionWithCourse(sessionId)
                    ?: throw IllegalStateException("Session not found.")
                val session = data.session
                val course = data.course
                val settings = container.settingsDataStore.settingsFlow.first()
                val langHint = runCatching { LanguageHint.valueOf(session.languageHint) }
                    .getOrDefault(LanguageHint.FA_EN)

                var transcriptText = session.transcript
                var words = container.sessionRepository.decodeWordAnnotations(session.wordAnnotationsJson)

                // Step A: Transcribe if transcript is not yet present
                if (transcriptText.isNullOrBlank()) {
                    val result = if (!session.interactionId.isNullOrBlank()) {
                        // Resume background polling directly without re-uploading!
                        updateProgress(sessionId, SessionStatus.TRANSCRIBING, "Resuming background transcription…", null)
                        container.transcribeClient.pollInteraction(
                            apiKey = apiKey,
                            interactionId = session.interactionId
                        ) { elapsedSec ->
                            updateProgress(
                                sessionId,
                                SessionStatus.TRANSCRIBING,
                                "Transcribing in background… (${FormatUtils.formatDuration(elapsedSec * 1000L)})",
                                null
                            )
                        }
                    } else {
                        // Extract / prepare audio on device
                        updateProgress(sessionId, SessionStatus.EXTRACTING, "Preparing audio…", 0f)
                        val prepared = container.audioPreprocessor.prepareForUpload(
                            uri = Uri.parse(session.sourceUri),
                            sourceMime = session.sourceMimeType,
                            displayName = session.title,
                            durationMs = session.durationMs,
                            sessionId = sessionId
                        ) { fraction, msg ->
                            updateProgress(sessionId, SessionStatus.EXTRACTING, msg, fraction)
                        }
                        tempAudioFile = prepared.file

                        // Upload via Files API if >= 15MB, otherwise inline base64
                        var uploadedUri: String? = null
                        var finalMime = prepared.mimeType
                        if (prepared.sizeBytes >= GeminiTranscribeClient.INLINE_MAX_BYTES) {
                            updateProgress(sessionId, SessionStatus.UPLOADING, "Starting upload…", 0f)
                            val uploaded = container.filesClient.uploadFileResumable(
                                apiKey = apiKey,
                                file = prepared.file,
                                mimeType = prepared.mimeType,
                                displayName = session.title
                            ) { sent, total ->
                                val frac = if (total > 0L) (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                                val msg = "Uploading ${FormatUtils.formatFileSize(sent)} / ${FormatUtils.formatFileSize(total)}"
                                updateProgress(sessionId, SessionStatus.UPLOADING, msg, frac)
                            }
                            uploadedUri = uploaded.uri
                            finalMime = uploaded.mimeType
                            container.sessionRepository.updateUploadedFileUri(sessionId, uploadedUri)
                        }

                        // Call Gemini Transcribe API
                        updateProgress(sessionId, SessionStatus.TRANSCRIBING, "Transcribing lecture…", null)
                        val vocabList = course.customVocabulary
                            .split(",", "،", "\n")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }

                        container.transcribeClient.transcribe(
                            apiKey = apiKey,
                            fileUri = uploadedUri,
                            inlineFile = if (uploadedUri == null) prepared.file else null,
                            mimeType = finalMime,
                            durationMs = session.durationMs,
                            languageHint = langHint,
                            customVocabulary = vocabList,
                            onInteractionCreated = { interactionId ->
                                container.sessionRepository.updateInteractionId(sessionId, interactionId)
                            },
                            onPollingProgress = { elapsedSec ->
                                updateProgress(
                                    sessionId,
                                    SessionStatus.TRANSCRIBING,
                                    "Transcribing lecture… (${FormatUtils.formatDuration(elapsedSec * 1000L)})",
                                    null
                                )
                            }
                        )
                    }

                    container.settingsDataStore.incrementTranscribeQuota()
                    transcriptText = result.transcript
                    words = result.words
                    container.sessionRepository.saveTranscript(sessionId, transcriptText, words)
                }

                // Step B: Summarize if requested
                if (session.summarizeAfter) {
                    updateProgress(sessionId, SessionStatus.SUMMARIZING, "Summarizing lecture with Gemini Flash-Lite…", null)
                    val dateDisplay = JalaliDateUtils.formatSessionDate(session.sessionDate, settings.useJalaliDate)
                    val formattedTranscript = TranscriptParagraphBuilder.formatForSummaryPrompt(
                        transcript = transcriptText.orEmpty(),
                        words = words
                    )

                    val summaryText = container.summarizeClient.summarize(
                        apiKey = apiKey,
                        courseName = course.name,
                        sessionDateDisplay = dateDisplay,
                        languageHint = langHint,
                        summaryLanguage = settings.summaryLanguage,
                        summaryLength = settings.summaryLength,
                        formattedTranscript = formattedTranscript
                    )

                    container.settingsDataStore.incrementSummarizeQuota()
                    val studyContent = StudyContentParser.parse(summaryText)
                    container.sessionRepository.saveSummaryAndComplete(sessionId, summaryText, studyContent)
                } else {
                    container.sessionRepository.updateSessionStatus(sessionId, SessionStatus.DONE, null)
                }
            } catch (e: CancellationException) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    container.sessionRepository.updateSessionStatus(
                        sessionId,
                        SessionStatus.FAILED,
                        "Cancelled by user."
                    )
                }
            } catch (e: GeminiApiException) {
                container.sessionRepository.updateInteractionId(sessionId, null)
                container.sessionRepository.updateSessionStatus(
                    sessionId,
                    SessionStatus.FAILED,
                    e.message ?: "Gemini API request failed."
                )
            } catch (e: Exception) {
                container.sessionRepository.updateInteractionId(sessionId, null)
                container.sessionRepository.updateSessionStatus(
                    sessionId,
                    SessionStatus.FAILED,
                    e.message ?: "Unexpected error during processing."
                )
            } finally {
                tempAudioFile?.let { runCatching { it.delete() } }
                activeSessionId = -1L
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun cancelCurrentSession(sessionId: Long) {
        currentJob?.cancel()
        serviceScope.launch {
            if (sessionId > 0L) {
                container.sessionRepository.updateSessionStatus(
                    sessionId,
                    SessionStatus.FAILED,
                    "Cancelled by user."
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun updateProgress(
        sessionId: Long,
        stage: SessionStatus,
        message: String,
        fraction: Float?
    ) {
        container.sessionRepository.updateSessionStatus(sessionId, stage, null)
        container.sessionRepository.reportProgress(
            ActiveProgress(
                sessionId = sessionId,
                stage = stage,
                message = message,
                fraction = fraction
            )
        )
        notificationManager.notify(NOTIFICATION_ID, buildNotification(sessionId, message, fraction))
    }

    private fun buildNotification(sessionId: Long, contentText: String, fraction: Float?): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val openPending = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, TranscriptionForegroundService::class.java).apply {
            action = ACTION_CANCEL
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val cancelPending = PendingIntent.getService(
            this,
            101,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.action_cancel), cancelPending)

        if (fraction != null) {
            builder.setProgress(100, (fraction * 100).toInt().coerceIn(0, 100), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        const val CHANNEL_ID = "lecturescribe_transcription"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_START_SESSION = "com.mahanoriginal.lecturescribe.action.START_SESSION"
        const val ACTION_CANCEL = "com.mahanoriginal.lecturescribe.action.CANCEL"
        const val EXTRA_SESSION_ID = "extra_session_id"

        fun createNotificationChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.channel_transcription_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_transcription_desc)
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }

        fun start(context: Context, sessionId: Long) {
            val intent = Intent(context, TranscriptionForegroundService::class.java).apply {
                action = ACTION_START_SESSION
                putExtra(EXTRA_SESSION_ID, sessionId)
            }
            context.startForegroundService(intent)
        }

        fun cancel(context: Context, sessionId: Long) {
            val intent = Intent(context, TranscriptionForegroundService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_SESSION_ID, sessionId)
            }
            context.startService(intent)
        }
    }
}
