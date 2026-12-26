package com.mahanoriginal.lecturescribe.data.remote

import com.mahanoriginal.lecturescribe.domain.model.LanguageHint
import com.mahanoriginal.lecturescribe.domain.model.SummaryLanguage
import com.mahanoriginal.lecturescribe.domain.model.SummaryLength

object SummaryPromptTemplate {

    private const val RAW_TEMPLATE = """You are summarizing a university lecture transcript for a student who will
study from your summary instead of re-listening.

Course: {{COURSE}}
Session date: {{DATE}}
Lecture language: {{LANGUAGE}}
Summary language: {{SUMMARY_LANGUAGE}}
Length: {{LENGTH}}

Produce, in this exact structure:
1. TL;DR — 3 sentences maximum.
2. Main topics — numbered, each with a one-line explanation.
3. Key concepts & definitions — term: definition, exactly as the lecturer defined them.
4. Formulas / rules / numbers — verbatim if present, else "none".
5. Examples the lecturer gave — brief.
6. Things the lecturer emphasized or repeated — these are exam signals; quote short phrases.
7. Assignments, deadlines, announcements — with dates if mentioned, else "none".
8. Likely exam questions — 5 questions based only on this lecture, each with a model answer.
9. Unclear parts — anything garbled in the transcript the student should re-listen to,
   with approximate timestamps if available.

Rules: use ONLY the transcript; never invent facts. Keep technical terms in
their original language (English terms stay English even in a Persian summary).
If the transcript mixes Persian and English, mirror that naturally.
Write for studying: dense, clear, no filler."""

    fun buildPrompt(
        courseName: String,
        sessionDateDisplay: String,
        languageHint: LanguageHint,
        summaryLanguage: SummaryLanguage,
        summaryLength: SummaryLength,
        formattedTranscript: String
    ): String {
        val header = RAW_TEMPLATE
            .replace("{{COURSE}}", courseName)
            .replace("{{DATE}}", sessionDateDisplay)
            .replace("{{LANGUAGE}}", languageHint.promptName())
            .replace("{{SUMMARY_LANGUAGE}}", summaryLanguage.promptValue)
            .replace("{{LENGTH}}", summaryLength.promptValue)

        return "$header\n\n---\nLECTURE TRANSCRIPT:\n$formattedTranscript"
    }
}
