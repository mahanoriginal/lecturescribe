package com.mahanoriginal.lecturescribe

import android.app.Application
import com.mahanoriginal.lecturescribe.di.AppContainer
import com.mahanoriginal.lecturescribe.service.TranscriptionForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LectureScribeApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        TranscriptionForegroundService.createNotificationChannel(this)

        // If the app was killed mid-transcription, mark any orphaned active sessions as INTERRUPTED
        // so the user sees a clear Resume/Retry action on relaunch (never a stuck spinner).
        appScope.launch {
            container.sessionRepository.markOrphanedSessionsInterrupted()
        }
    }
}
