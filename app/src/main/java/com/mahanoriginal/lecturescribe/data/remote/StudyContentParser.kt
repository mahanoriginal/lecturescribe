package com.mahanoriginal.lecturescribe.data.remote

import com.mahanoriginal.lecturescribe.domain.model.ExamQuestion
import com.mahanoriginal.lecturescribe.domain.model.FlashcardItem
import com.mahanoriginal.lecturescribe.domain.model.GlossaryItem
import com.mahanoriginal.lecturescribe.domain.model.StudyContent

/**
 * Extracts structured Glossary (Section 3), Exam Questions (Section 8), and Flashcards
 * from the Markdown summary text. Never throws; returns empty lists if format deviates,
 * so the raw summary is always preserved and shown intact.
 */
object StudyContentParser {

    private val sectionHeaderRegex = Regex("^(?:#{1,3}\\s*)?(?:\\*\\*)?([1-9])\\.(?:\\*\\*)?\\s+(.+)$")

    fun parse(summaryMarkdown: String): StudyContent {
        return runCatching {
            val sections = splitIntoSections(summaryMarkdown)
            val glossary = parseGlossary(sections[3].orEmpty())
            val examQuestions = parseExamQuestions(sections[8].orEmpty())
            val flashcards = buildFlashcards(glossary, examQuestions)
            StudyContent(
                glossary = glossary,
                examQuestions = examQuestions,
                flashcards = flashcards
            )
        }.getOrElse { StudyContent() }
    }

    private fun splitIntoSections(text: String): Map<Int, String> {
        val result = mutableMapOf<Int, StringBuilder>()
        var currentSection: Int? = null
        text.lines().forEach { line ->
            val trimmed = line.trim()
            val match = sectionHeaderRegex.matchEntire(trimmed)
            if (match != null) {
                val num = match.groupValues[1].toIntOrNull()
                if (num != null && num in 1..9) {
                    currentSection = num
                    result.getOrPut(num) { StringBuilder() }
                    return@forEach
                }
            }
            currentSection?.let { sec ->
                result.getOrPut(sec) { StringBuilder() }.appendLine(line)
            }
        }
        return result.mapValues { it.value.toString().trim() }
    }

    private fun parseGlossary(sectionText: String): List<GlossaryItem> {
        if (sectionText.isBlank()) return emptyList()
        val items = mutableListOf<GlossaryItem>()
        sectionText.lines().forEach { rawLine ->
            val line = rawLine.trim()
                .removePrefix("-")
                .removePrefix("*")
                .removePrefix("•")
                .trim()
                .replace(Regex("^\\d+\\.\\s*"), "")
            if (line.isBlank()) return@forEach

            val sepIdx = findTermSeparator(line)
            if (sepIdx > 0 && sepIdx < line.length - 1) {
                val term = line.substring(0, sepIdx).replace("**", "").trim()
                val def = line.substring(sepIdx + 1).replace("**", "").trim()
                if (term.isNotBlank() && def.isNotBlank()) {
                    items.add(GlossaryItem(term = term, definition = def))
                }
            }
        }
        return items
    }

    private fun findTermSeparator(line: String): Int {
        val colon = line.indexOf(':')
        if (colon in 1..80) return colon
        val persianColon = line.indexOf('：')
        if (persianColon in 1..80) return persianColon
        val dash = line.indexOf(" — ")
        if (dash in 1..80) return dash
        return -1
    }

    private fun parseExamQuestions(sectionText: String): List<ExamQuestion> {
        if (sectionText.isBlank()) return emptyList()
        val lines = sectionText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val questions = mutableListOf<ExamQuestion>()

        var currentQ: StringBuilder? = null
        var currentA: StringBuilder? = null
        var inAnswer = false

        fun flush() {
            val q = currentQ?.toString()?.replace("**", "")?.trim().orEmpty()
            val a = currentA?.toString()?.replace("**", "")?.trim().orEmpty()
            if (q.isNotBlank()) {
                questions.add(ExamQuestion(question = q, answer = a.ifBlank { "See lecture summary." }))
            }
            currentQ = null
            currentA = null
            inAnswer = false
        }

        val qStartRegex = Regex("^(?:[-*•]\\s*)?(?:\\*\\*)?(?:Q\\d+|\\d+[.)]|سوال\\s*\\d+|پرسش\\s*\\d+)[:.)\\s*]+(.+)", RegexOption.IGNORE_CASE)
        val aStartRegex = Regex("^(?:[-*•]\\s*)?(?:\\*\\*)?(?:Model\\s*Answer|Answer|A\\d*|پاسخ\\s*نمونه|پاسخ|جواب)[:.)\\s*]+(.+)", RegexOption.IGNORE_CASE)

        for (line in lines) {
            val aMatch = aStartRegex.matchEntire(line)
            if (aMatch != null && currentQ != null) {
                inAnswer = true
                currentA = StringBuilder(aMatch.groupValues[1].trim())
                continue
            }
            val qMatch = qStartRegex.matchEntire(line)
            if (qMatch != null) {
                flush()
                currentQ = StringBuilder(qMatch.groupValues[1].trim())
                inAnswer = false
                continue
            }
            if (inAnswer) {
                currentA?.append(" ")?.append(line)
            } else if (currentQ != null) {
                currentQ?.append(" ")?.append(line)
            }
        }
        flush()
        return questions
    }

    private fun buildFlashcards(
        glossary: List<GlossaryItem>,
        examQuestions: List<ExamQuestion>
    ): List<FlashcardItem> {
        val cards = mutableListOf<FlashcardItem>()
        glossary.forEach { item ->
            cards.add(
                FlashcardItem(
                    index = cards.size,
                    front = item.term,
                    back = item.definition,
                    category = "Key Term"
                )
            )
        }
        examQuestions.forEach { eq ->
            cards.add(
                FlashcardItem(
                    index = cards.size,
                    front = eq.question,
                    back = eq.answer,
                    category = "Exam Q&A"
                )
            )
        }
        return cards
    }
}
