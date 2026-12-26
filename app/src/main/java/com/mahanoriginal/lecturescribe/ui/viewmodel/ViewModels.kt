package com.mahanoriginal.lecturescribe.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mahanoriginal.lecturescribe.data.local.db.CourseEntity
import com.mahanoriginal.lecturescribe.data.local.db.SessionEntity
import com.mahanoriginal.lecturescribe.data.local.db.SessionWithCourse
import com.mahanoriginal.lecturescribe.di.AppContainer
import com.mahanoriginal.lecturescribe.domain.model.ActiveProgress
import com.mahanoriginal.lecturescribe.domain.model.FlashcardStatus
import com.mahanoriginal.lecturescribe.domain.model.LanguageHint
import com.mahanoriginal.lecturescribe.domain.model.QuotaUsage
import com.mahanoriginal.lecturescribe.domain.model.SessionStatus
import com.mahanoriginal.lecturescribe.domain.model.StudyContent
import com.mahanoriginal.lecturescribe.domain.model.SummaryLanguage
import com.mahanoriginal.lecturescribe.domain.model.SummaryLength
import com.mahanoriginal.lecturescribe.domain.model.ThemeMode
import com.mahanoriginal.lecturescribe.domain.model.TranscriptParagraph
import com.mahanoriginal.lecturescribe.domain.model.UserSettings
import com.mahanoriginal.lecturescribe.domain.model.WordAnnotation
import com.mahanoriginal.lecturescribe.media.MediaFileInfo
import com.mahanoriginal.lecturescribe.service.TranscriptionForegroundService
import com.mahanoriginal.lecturescribe.util.JalaliDateUtils
import com.mahanoriginal.lecturescribe.util.TranscriptParagraphBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Library ViewModel
// ---------------------------------------------------------------------------
data class LibraryUiState(
    val courses: List<CourseEntity> = emptyList(),
    val groupedSessions: Map<CourseEntity, List<SessionWithCourse>> = emptyMap(),
    val activeProgress: Map<Long, ActiveProgress> = emptyMap(),
    val searchQuery: String = "",
    val selectedCourseId: Long? = null,
    val useJalaliDate: Boolean = true,
    val hasApiKey: Boolean = false
)

class LibraryViewModel(private val container: AppContainer) : ViewModel() {
    private val searchQuery = MutableStateFlow("")
    private val selectedCourseId = MutableStateFlow<Long?>(null)
    private val hasApiKey = MutableStateFlow(container.secureKeyStore.hasApiKey())
    private var lastDeletedSession: SessionEntity? = null

    val uiState: StateFlow<LibraryUiState> = combine(
        container.sessionRepository.observeCourses(),
        container.sessionRepository.observeSessionsWithCourse(),
        container.sessionRepository.activeProgress,
        container.settingsDataStore.settingsFlow,
        combine(searchQuery, selectedCourseId, hasApiKey) { q, cid, key -> Triple(q, cid, key) }
    ) { courses, sessions, progress, settings, filters ->
        val (query, filterCourseId, keyPresent) = filters
        val trimmedQuery = query.trim()

        val filtered = sessions.filter { item ->
            val matchesCourse = filterCourseId == null || item.course.id == filterCourseId
            val matchesQuery = if (trimmedQuery.isEmpty()) true else {
                item.session.title.contains(trimmedQuery, ignoreCase = true) ||
                    item.course.name.contains(trimmedQuery, ignoreCase = true) ||
                    item.session.transcript?.contains(trimmedQuery, ignoreCase = true) == true ||
                    item.session.summary?.contains(trimmedQuery, ignoreCase = true) == true
            }
            matchesCourse && matchesQuery
        }

        // Group by course, ordered by most recent session in each course
        val grouped = filtered
            .groupBy { it.course }
            .entries
            .sortedByDescending { (_, list) -> list.maxOfOrNull { it.session.createdAt } ?: 0L }
            .associate { it.key to it.value }

        LibraryUiState(
            courses = courses,
            groupedSessions = grouped,
            activeProgress = progress,
            searchQuery = query,
            selectedCourseId = filterCourseId,
            useJalaliDate = settings.useJalaliDate,
            hasApiKey = keyPresent
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUiState())

    fun refreshApiKeyStatus() {
        hasApiKey.value = container.secureKeyStore.hasApiKey()
    }

    fun onSearchQueryChange(q: String) {
        searchQuery.value = q
    }

    fun onSelectCourseFilter(courseId: Long?) {
        selectedCourseId.value = if (selectedCourseId.value == courseId) null else courseId
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            lastDeletedSession = container.sessionRepository.deleteSession(sessionId)
        }
    }

    fun undoDelete() {
        val toRestore = lastDeletedSession ?: return
        lastDeletedSession = null
        viewModelScope.launch {
            container.sessionRepository.restoreSession(toRestore)
        }
    }
}

// ---------------------------------------------------------------------------
// New Session ViewModel
// ---------------------------------------------------------------------------
data class NewSessionUiState(
    val fileInfo: MediaFileInfo? = null,
    val isInspectingFile: Boolean = false,
    val fileError: String? = null,
    val courses: List<CourseEntity> = emptyList(),
    val selectedCourse: CourseEntity? = null,
    val title: String = "",
    val sessionDateIso: String = JalaliDateUtils.todayIso(),
    val useJalaliDate: Boolean = true,
    val languageHint: LanguageHint = LanguageHint.FA_EN,
    val customVocabulary: String = "",
    val hasApiKey: Boolean = false,
    val isSubmitting: Boolean = false
)

class NewSessionViewModel(private val container: AppContainer) : ViewModel() {
    private val _uiState = MutableStateFlow(
        NewSessionUiState(hasApiKey = container.secureKeyStore.hasApiKey())
    )
    val uiState: StateFlow<NewSessionUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val settings = container.settingsDataStore.settingsFlow.first()
            _uiState.update {
                it.copy(
                    languageHint = settings.defaultLanguageHint,
                    useJalaliDate = settings.useJalaliDate
                )
            }
        }
        viewModelScope.launch {
            container.sessionRepository.observeCourses().collect { courses ->
                _uiState.update { state ->
                    val current = state.selectedCourse?.let { sel -> courses.find { it.id == sel.id } }
                        ?: courses.firstOrNull()
                    state.copy(
                        courses = courses,
                        selectedCourse = current,
                        customVocabulary = if (state.selectedCourse == null && current != null) {
                            current.customVocabulary
                        } else state.customVocabulary
                    )
                }
            }
        }
    }

    fun refreshApiKeyStatus() {
        _uiState.update { it.copy(hasApiKey = container.secureKeyStore.hasApiKey()) }
    }

    fun onFilePicked(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingFile = true, fileError = null) }
            runCatching {
                container.audioPreprocessor.inspectUri(uri)
            }.onSuccess { info ->
                val defaultTitle = info.displayName.substringBeforeLast('.').ifBlank { info.displayName }
                _uiState.update {
                    it.copy(
                        fileInfo = info,
                        isInspectingFile = false,
                        title = defaultTitle,
                        sessionDateIso = info.fileDateIso
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isInspectingFile = false,
                        fileError = err.message ?: "Could not read selected file."
                    )
                }
            }
        }
    }

    fun onSelectCourse(course: CourseEntity) {
        _uiState.update {
            it.copy(
                selectedCourse = course,
                customVocabulary = course.customVocabulary
            )
        }
    }

    fun onCreateCourse(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val course = container.sessionRepository.getOrCreateCourse(name.trim())
            _uiState.update {
                it.copy(
                    selectedCourse = course,
                    customVocabulary = course.customVocabulary
                )
            }
        }
    }

    fun onTitleChange(title: String) = _uiState.update { it.copy(title = title) }

    fun onDateSelected(iso: String, useJalali: Boolean) {
        _uiState.update { it.copy(sessionDateIso = iso, useJalaliDate = useJalali) }
        viewModelScope.launch { container.settingsDataStore.setUseJalaliDate(useJalali) }
    }

    fun onLanguageHintChange(hint: LanguageHint) = _uiState.update { it.copy(languageHint = hint) }

    fun onVocabularyChange(vocab: String) = _uiState.update { it.copy(customVocabulary = vocab) }

    fun submitSession(context: Context, summarizeAfter: Boolean, onCreated: (Long) -> Unit) {
        val state = _uiState.value
        val file = state.fileInfo ?: return
        if (!container.secureKeyStore.hasApiKey()) {
            _uiState.update { it.copy(hasApiKey = false, fileError = "Add your Gemini API key in Settings first.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, fileError = null) }
            try {
                val course = state.selectedCourse
                    ?: container.sessionRepository.getOrCreateCourse("General", state.customVocabulary)
                if (state.customVocabulary.trim() != course.customVocabulary.trim()) {
                    container.sessionRepository.updateCourseVocabulary(course.id, state.customVocabulary)
                }

                val sessionId = container.sessionRepository.createSession(
                    courseId = course.id,
                    title = state.title.ifBlank { file.displayName },
                    sessionDateIso = state.sessionDateIso,
                    durationMs = file.durationMs,
                    sourceUri = file.uri.toString(),
                    sourceMimeType = file.mimeType,
                    languageHint = state.languageHint,
                    summarizeAfter = summarizeAfter
                )
                TranscriptionForegroundService.start(context, sessionId)
                _uiState.update { it.copy(isSubmitting = false) }
                onCreated(sessionId)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSubmitting = false, fileError = e.message ?: "Failed to start session.")
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Session Detail ViewModel
// ---------------------------------------------------------------------------
data class SessionDetailUiState(
    val data: SessionWithCourse? = null,
    val progress: ActiveProgress? = null,
    val paragraphs: List<TranscriptParagraph> = emptyList(),
    val words: List<WordAnnotation> = emptyList(),
    val studyContent: StudyContent = StudyContent(),
    val flashcardStates: Map<Int, FlashcardStatus> = emptyMap(),
    val useJalaliDate: Boolean = true,
    val transcriptFontSizeSp: Float = 16f
)

class SessionDetailViewModel(
    private val sessionId: Long,
    private val container: AppContainer
) : ViewModel() {

    val uiState: StateFlow<SessionDetailUiState> = combine(
        container.sessionRepository.observeSessionWithCourse(sessionId),
        container.sessionRepository.activeProgress,
        container.sessionRepository.observeFlashcardStates(sessionId),
        container.settingsDataStore.settingsFlow
    ) { sessionWithCourse, progressMap, cardStates, settings ->
        val words = container.sessionRepository.decodeWordAnnotations(
            sessionWithCourse?.session?.wordAnnotationsJson
        )
        val paragraphs = TranscriptParagraphBuilder.buildParagraphs(
            transcript = sessionWithCourse?.session?.transcript.orEmpty(),
            words = words
        )
        val study = container.sessionRepository.decodeStudyContent(
            sessionWithCourse?.session?.studyJson
        )
        val stateMap = cardStates.associate { entity ->
            entity.cardIndex to (runCatching { FlashcardStatus.valueOf(entity.status) }
                .getOrDefault(FlashcardStatus.UNSEEN))
        }
        SessionDetailUiState(
            data = sessionWithCourse,
            progress = progressMap[sessionId],
            paragraphs = paragraphs,
            words = words,
            studyContent = study,
            flashcardStates = stateMap,
            useJalaliDate = settings.useJalaliDate,
            transcriptFontSizeSp = settings.transcriptFontSizeSp
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SessionDetailUiState())

    fun retryOrResume(context: Context) {
        TranscriptionForegroundService.start(context, sessionId)
    }

    fun summarizeNow(context: Context) {
        viewModelScope.launch {
            val current = container.sessionRepository.getSessionWithCourse(sessionId)?.session ?: return@launch
            if (!current.summarizeAfter) {
                container.database.sessionDao().update(current.copy(summarizeAfter = true))
            }
            TranscriptionForegroundService.start(context, sessionId)
        }
    }

    fun cancelProcessing(context: Context) {
        TranscriptionForegroundService.cancel(context, sessionId)
    }

    fun deleteSession(onDeleted: () -> Unit) {
        viewModelScope.launch {
            container.sessionRepository.deleteSession(sessionId)
            onDeleted()
        }
    }

    fun updateSessionDate(isoDate: String, useJalali: Boolean) {
        viewModelScope.launch {
            container.sessionRepository.updateSessionDate(sessionId, isoDate)
            container.settingsDataStore.setUseJalaliDate(useJalali)
        }
    }

    fun adjustFontSize(deltaSp: Float) {
        viewModelScope.launch {
            val current = uiState.value.transcriptFontSizeSp
            container.settingsDataStore.setTranscriptFontSize(current + deltaSp)
        }
    }

    fun markFlashcard(cardIndex: Int, status: FlashcardStatus) {
        viewModelScope.launch {
            container.sessionRepository.setFlashcardStatus(sessionId, cardIndex, status)
        }
    }
}

// ---------------------------------------------------------------------------
// Settings ViewModel
// ---------------------------------------------------------------------------
data class SettingsUiState(
    val apiKeyInput: String = "",
    val hasSavedKey: Boolean = false,
    val isTestingConnection: Boolean = false,
    val testResultMessage: String? = null,
    val testSucceeded: Boolean? = null,
    val settings: UserSettings = UserSettings(),
    val quota: QuotaUsage = QuotaUsage()
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val apiKeyInput = MutableStateFlow(container.secureKeyStore.getApiKey().orEmpty())
    private val testState = MutableStateFlow<Triple<Boolean, String?, Boolean?>>(Triple(false, null, null))

    val uiState: StateFlow<SettingsUiState> = combine(
        apiKeyInput,
        testState,
        container.settingsDataStore.settingsFlow,
        container.settingsDataStore.quotaFlow
    ) { key, test, settings, quota ->
        SettingsUiState(
            apiKeyInput = key,
            hasSavedKey = container.secureKeyStore.hasApiKey(),
            isTestingConnection = test.first,
            testResultMessage = test.second,
            testSucceeded = test.third,
            settings = settings,
            quota = quota
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

    fun onApiKeyChange(newKey: String) {
        apiKeyInput.value = newKey
        testState.value = Triple(false, null, null)
    }

    fun saveApiKey() {
        container.secureKeyStore.setApiKey(apiKeyInput.value)
        testState.value = Triple(false, "API key saved encrypted on device.", true)
    }

    fun testConnection() {
        val key = apiKeyInput.value.trim()
        container.secureKeyStore.setApiKey(key)
        viewModelScope.launch {
            testState.value = Triple(true, "Testing connection…", null)
            val result = container.summarizeClient.testConnection(key)
            result.onSuccess { msg ->
                testState.value = Triple(false, msg, true)
            }.onFailure { err ->
                testState.value = Triple(false, err.message ?: "Connection failed.", false)
            }
        }
    }

    fun setDefaultLanguageHint(hint: LanguageHint) = viewModelScope.launch {
        container.settingsDataStore.setDefaultLanguageHint(hint)
    }

    fun setSummaryLanguage(language: SummaryLanguage) = viewModelScope.launch {
        container.settingsDataStore.setSummaryLanguage(language)
    }

    fun setSummaryLength(length: SummaryLength) = viewModelScope.launch {
        container.settingsDataStore.setSummaryLength(length)
    }

    fun setUseJalaliDate(useJalali: Boolean) = viewModelScope.launch {
        container.settingsDataStore.setUseJalaliDate(useJalali)
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch {
        container.settingsDataStore.setThemeMode(mode)
    }
}

class SimpleViewModelFactory<T : ViewModel>(private val creator: () -> T) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
}
