package com.mahanoriginal.lecturescribe.domain.model

import kotlinx.serialization.Serializable

enum class SessionStatus {
    QUEUED,
    EXTRACTING,
    UPLOADING,
    TRANSCRIBING,
    SUMMARIZING,
    DONE,
    FAILED,
    INTERRUPTED;

    fun isActive(): Boolean = this == QUEUED || this == EXTRACTING ||
        this == UPLOADING || this == TRANSCRIBING || this == SUMMARIZING
}

enum class LanguageHint(val label: String, val codes: List<String>?) {
    FA_EN("Persian + English", listOf("fa-IR", "en-US")),
    FA_ONLY("Persian only", listOf("fa-IR")),
    EN_ONLY("English only", listOf("en-US")),
    AUTO("Auto-detect", null);

    fun promptName(): String = when (this) {
        FA_EN -> "Mixed Persian and English"
        FA_ONLY -> "Persian"
        EN_ONLY -> "English"
        AUTO -> "Auto-detected"
    }
}

enum class SummaryLanguage(val label: String, val promptValue: String) {
    AUTO("Auto (lecture language)", "Same as lecture language"),
    PERSIAN("Persian", "Persian (Farsi)"),
    ENGLISH("English", "English")
}

enum class SummaryLength(val label: String, val promptValue: String) {
    SHORT("Short", "Short (concise high-yield revision)"),
    STANDARD("Standard", "Standard (balanced study notes)"),
    DETAILED("Detailed", "Detailed (comprehensive exam prep)")
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class FlashcardStatus {
    UNSEEN,
    KNOWN,
    UNKNOWN
}

@Serializable
data class WordAnnotation(
    val text: String,
    val speaker: String? = null,
    val languageCode: String? = null,
    val startSeconds: Double = 0.0,
    val endSeconds: Double = 0.0,
    val startByteIndex: Int? = null,
    val endByteIndex: Int? = null
)

data class TranscriptParagraph(
    val index: Int,
    val text: String,
    val startSeconds: Double,
    val endSeconds: Double,
    val speaker: String? = null
)

@Serializable
data class GlossaryItem(
    val term: String,
    val definition: String
)

@Serializable
data class ExamQuestion(
    val question: String,
    val answer: String
)

@Serializable
data class FlashcardItem(
    val index: Int,
    val front: String,
    val back: String,
    val category: String = "Concept"
)

@Serializable
data class StudyContent(
    val glossary: List<GlossaryItem> = emptyList(),
    val examQuestions: List<ExamQuestion> = emptyList(),
    val flashcards: List<FlashcardItem> = emptyList()
)

data class ActiveProgress(
    val sessionId: Long,
    val stage: SessionStatus,
    val message: String,
    val fraction: Float? = null // null = indeterminate
)

data class UserSettings(
    val defaultLanguageHint: LanguageHint = LanguageHint.FA_EN,
    val summaryLanguage: SummaryLanguage = SummaryLanguage.AUTO,
    val summaryLength: SummaryLength = SummaryLength.STANDARD,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useJalaliDate: Boolean = true,
    val transcriptFontSizeSp: Float = 16f
)

data class QuotaUsage(
    val transcribeUsed: Int = 0,
    val transcribeLimit: Int = 300,
    val summarizeUsed: Int = 0,
    val summarizeLimit: Int = 500,
    val pacificDate: String = ""
)
