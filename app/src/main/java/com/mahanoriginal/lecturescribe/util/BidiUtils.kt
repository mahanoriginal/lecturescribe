package com.mahanoriginal.lecturescribe.util

import com.mahanoriginal.lecturescribe.domain.model.TranscriptParagraph
import com.mahanoriginal.lecturescribe.domain.model.WordAnnotation
import java.util.Locale

object BidiUtils {

    /**
     * Detects whether a paragraph's dominant direction is RTL (Persian/Arabic/Hebrew)
     * based on the first strong directional character. Never reverses strings manually.
     */
    fun isRtlParagraph(text: String): Boolean {
        for (ch in text) {
            val dir = Character.getDirectionality(ch)
            when (dir) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
            }
        }
        return false
    }
}

object TranscriptParagraphBuilder {

    private const val PAUSE_THRESHOLD_SECONDS = 2.0

    /**
     * Splits word annotations into readable paragraphs whenever a pause > 2.0s occurs
     * (or speaker changes). Falls back cleanly to line-based paragraphs if no word timestamps exist.
     */
    fun buildParagraphs(transcript: String, words: List<WordAnnotation>): List<TranscriptParagraph> {
        if (words.isEmpty()) {
            return transcript.split(Regex("\n\\s*\n|\n"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapIndexed { idx, line ->
                    TranscriptParagraph(
                        index = idx,
                        text = line,
                        startSeconds = 0.0,
                        endSeconds = 0.0
                    )
                }
        }

        val paragraphs = mutableListOf<TranscriptParagraph>()
        val currentWords = mutableListOf<WordAnnotation>()

        fun flush() {
            if (currentWords.isEmpty()) return
            val joined = currentWords.joinToString(" ") { it.text }
                .replace(" ،", "،")
                .replace(" .", ".")
                .replace(" ؟", "؟")
                .replace(" ,", ",")
                .replace(" ?", "?")
                .trim()
            paragraphs.add(
                TranscriptParagraph(
                    index = paragraphs.size,
                    text = joined,
                    startSeconds = currentWords.first().startSeconds,
                    endSeconds = currentWords.last().endSeconds,
                    speaker = currentWords.first().speaker
                )
            )
            currentWords.clear()
        }

        for (word in words) {
            if (currentWords.isNotEmpty()) {
                val prev = currentWords.last()
                val pause = word.startSeconds - prev.endSeconds
                val speakerChanged = prev.speaker != null && word.speaker != null && prev.speaker != word.speaker
                if (pause > PAUSE_THRESHOLD_SECONDS || speakerChanged) {
                    flush()
                }
            }
            currentWords.add(word)
        }
        flush()
        return paragraphs
    }

    fun formatForSummaryPrompt(transcript: String, words: List<WordAnnotation>): String {
        val paragraphs = buildParagraphs(transcript, words)
        if (paragraphs.isEmpty()) return transcript
        if (words.isEmpty()) return transcript
        return paragraphs.joinToString("\n\n") { p ->
            "[${FormatUtils.formatTimestamp(p.startSeconds)}] ${p.text}"
        }
    }
}

object FormatUtils {
    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSec = durationMs / 1000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatTimestamp(seconds: Double): String {
        val totalSec = seconds.toLong().coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, secs)
        }
    }

    fun formatSrtTimestamp(seconds: Double): String {
        val totalMs = (seconds * 1000.0).toLong().coerceAtLeast(0L)
        val hours = totalMs / 3_600_000L
        val minutes = (totalMs % 3_600_000L) / 60_000L
        val secs = (totalMs % 60_000L) / 1000L
        val millis = totalMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, secs, millis)
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
