package com.mahanoriginal.lecturescribe.data.repository

import com.mahanoriginal.lecturescribe.data.local.db.CourseDao
import com.mahanoriginal.lecturescribe.data.local.db.CourseEntity
import com.mahanoriginal.lecturescribe.data.local.db.FlashcardStateDao
import com.mahanoriginal.lecturescribe.data.local.db.FlashcardStateEntity
import com.mahanoriginal.lecturescribe.data.local.db.SessionDao
import com.mahanoriginal.lecturescribe.data.local.db.SessionEntity
import com.mahanoriginal.lecturescribe.data.local.db.SessionWithCourse
import com.mahanoriginal.lecturescribe.domain.model.ActiveProgress
import com.mahanoriginal.lecturescribe.domain.model.FlashcardStatus
import com.mahanoriginal.lecturescribe.domain.model.LanguageHint
import com.mahanoriginal.lecturescribe.domain.model.SessionStatus
import com.mahanoriginal.lecturescribe.domain.model.StudyContent
import com.mahanoriginal.lecturescribe.domain.model.WordAnnotation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SessionRepository(
    private val courseDao: CourseDao,
    private val sessionDao: SessionDao,
    private val flashcardStateDao: FlashcardStateDao,
    private val json: Json
) {
    private val _activeProgress = MutableStateFlow<Map<Long, ActiveProgress>>(emptyMap())
    val activeProgress: StateFlow<Map<Long, ActiveProgress>> = _activeProgress.asStateFlow()

    fun observeCourses(): Flow<List<CourseEntity>> = courseDao.observeAll()

    fun observeSessionsWithCourse(): Flow<List<SessionWithCourse>> = sessionDao.observeAllWithCourse()

    fun observeSessionWithCourse(sessionId: Long): Flow<SessionWithCourse?> =
        sessionDao.observeByIdWithCourse(sessionId)

    fun observeFlashcardStates(sessionId: Long): Flow<List<FlashcardStateEntity>> =
        flashcardStateDao.observeForSession(sessionId)

    suspend fun getOrCreateCourse(name: String, vocabulary: String = ""): CourseEntity {
        val trimmed = name.trim()
        val existing = courseDao.getByName(trimmed)
        if (existing != null) {
            if (vocabulary.isNotBlank() && vocabulary != existing.customVocabulary) {
                courseDao.updateVocabulary(existing.id, vocabulary)
                return existing.copy(customVocabulary = vocabulary)
            }
            return existing
        }
        val id = courseDao.insert(CourseEntity(name = trimmed, customVocabulary = vocabulary))
        return CourseEntity(id = id, name = trimmed, customVocabulary = vocabulary)
    }

    suspend fun updateCourseVocabulary(courseId: Long, vocabulary: String) {
        courseDao.updateVocabulary(courseId, vocabulary.trim())
    }

    suspend fun createSession(
        courseId: Long,
        title: String,
        sessionDateIso: String,
        durationMs: Long,
        sourceUri: String,
        sourceMimeType: String,
        languageHint: LanguageHint,
        summarizeAfter: Boolean
    ): Long {
        val entity = SessionEntity(
            courseId = courseId,
            title = title.trim(),
            sessionDate = sessionDateIso,
            durationMs = durationMs,
            status = SessionStatus.QUEUED.name,
            sourceUri = sourceUri,
            sourceMimeType = sourceMimeType,
            languageHint = languageHint.name,
            summarizeAfter = summarizeAfter
        )
        return sessionDao.insert(entity)
    }

    suspend fun getSessionWithCourse(sessionId: Long): SessionWithCourse? =
        sessionDao.getByIdWithCourse(sessionId)

    suspend fun deleteSession(sessionId: Long): SessionEntity? {
        val existing = sessionDao.getById(sessionId)
        if (existing != null) {
            sessionDao.deleteById(sessionId)
        }
        clearProgress(sessionId)
        return existing
    }

    suspend fun restoreSession(session: SessionEntity) {
        sessionDao.insert(session)
    }

    suspend fun updateSessionStatus(sessionId: Long, status: SessionStatus, errorMessage: String? = null) {
        sessionDao.updateStatus(sessionId, status.name, errorMessage)
        if (!status.isActive()) {
            clearProgress(sessionId)
        }
    }

    suspend fun updateInteractionId(sessionId: Long, interactionId: String?) {
        sessionDao.updateInteractionId(sessionId, interactionId)
    }

    suspend fun updateUploadedFileUri(sessionId: Long, uri: String?) {
        sessionDao.updateUploadedFileUri(sessionId, uri)
    }

    suspend fun updateSessionDate(sessionId: Long, isoDate: String) {
        sessionDao.updateSessionDate(sessionId, isoDate)
    }

    suspend fun saveTranscript(sessionId: Long, transcript: String, words: List<WordAnnotation>) {
        val wordsJson = if (words.isNotEmpty()) json.encodeToString(words) else null
        sessionDao.saveTranscript(sessionId, transcript, wordsJson)
    }

    suspend fun saveSummaryAndComplete(sessionId: Long, summary: String, studyContent: StudyContent) {
        val studyJson = json.encodeToString(studyContent)
        sessionDao.saveSummaryAndComplete(sessionId, summary, studyJson)
        clearProgress(sessionId)
    }

    suspend fun setFlashcardStatus(sessionId: Long, cardIndex: Int, status: FlashcardStatus) {
        flashcardStateDao.upsert(
            FlashcardStateEntity(
                sessionId = sessionId,
                cardIndex = cardIndex,
                status = status.name
            )
        )
    }

    suspend fun markOrphanedSessionsInterrupted() {
        sessionDao.markOrphanedActiveAsInterrupted(
            reason = "Transcription was interrupted when the app closed. Tap Resume or Retry."
        )
    }

    fun reportProgress(progress: ActiveProgress) {
        _activeProgress.update { it + (progress.sessionId to progress) }
    }

    fun clearProgress(sessionId: Long) {
        _activeProgress.update { it - sessionId }
    }

    fun decodeWordAnnotations(wordsJson: String?): List<WordAnnotation> {
        if (wordsJson.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<WordAnnotation>>(wordsJson) }.getOrDefault(emptyList())
    }

    fun decodeStudyContent(studyJson: String?): StudyContent {
        if (studyJson.isNullOrBlank()) return StudyContent()
        return runCatching { json.decodeFromString<StudyContent>(studyJson) }.getOrDefault(StudyContent())
    }
}
