package com.mahanoriginal.lecturescribe.export

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.mahanoriginal.lecturescribe.R
import com.mahanoriginal.lecturescribe.data.local.db.SessionWithCourse
import com.mahanoriginal.lecturescribe.domain.model.WordAnnotation
import com.mahanoriginal.lecturescribe.util.BidiUtils
import com.mahanoriginal.lecturescribe.util.FormatUtils
import com.mahanoriginal.lecturescribe.util.JalaliDateUtils
import com.mahanoriginal.lecturescribe.util.TranscriptParagraphBuilder
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    TXT("txt", "text/plain", "Transcript (.txt)"),
    MD("md", "text/markdown", "Summary (.md)"),
    SRT("srt", "application/x-subrip", "Subtitles (.srt)"),
    PDF("pdf", "application/pdf", "Summary PDF (.pdf)")
}

class SessionExporter(private val context: Context) {

    fun suggestedFileName(data: SessionWithCourse, format: ExportFormat): String {
        val safeTitle = data.session.title
            .replace(Regex("[^\\p{L}\\p{N}_\\- ]"), "")
            .trim()
            .replace(" ", "_")
            .take(48)
            .ifBlank { "lecture_${data.session.id}" }
        return "${safeTitle}.${format.extension}"
    }

    fun writeToCacheAndBuildShareIntent(
        data: SessionWithCourse,
        words: List<WordAnnotation>,
        format: ExportFormat,
        useJalali: Boolean
    ): Intent {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportDir, suggestedFileName(data, format))
        FileOutputStream(file).use { out ->
            writeExport(data, words, format, useJalali, out)
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${data.course.name} — ${data.session.title}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun writeToUri(
        targetUri: Uri,
        data: SessionWithCourse,
        words: List<WordAnnotation>,
        format: ExportFormat,
        useJalali: Boolean
    ) {
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
            writeExport(data, words, format, useJalali, out)
        } ?: throw IllegalStateException("Could not open destination file for writing.")
    }

    private fun writeExport(
        data: SessionWithCourse,
        words: List<WordAnnotation>,
        format: ExportFormat,
        useJalali: Boolean,
        output: OutputStream
    ) {
        when (format) {
            ExportFormat.TXT -> {
                val content = buildTranscriptText(data, words, useJalali)
                output.write(content.toByteArray(Charsets.UTF_8))
            }
            ExportFormat.MD -> {
                val content = buildSummaryMarkdown(data, useJalali)
                output.write(content.toByteArray(Charsets.UTF_8))
            }
            ExportFormat.SRT -> {
                val content = buildSrtSubtitles(data.session.transcript.orEmpty(), words)
                output.write(content.toByteArray(Charsets.UTF_8))
            }
            ExportFormat.PDF -> {
                writeSummaryPdf(data, useJalali, output)
            }
        }
    }

    fun buildTranscriptText(
        data: SessionWithCourse,
        words: List<WordAnnotation>,
        useJalali: Boolean
    ): String {
        val dateStr = JalaliDateUtils.formatSessionDate(data.session.sessionDate, useJalali)
        val paragraphs = TranscriptParagraphBuilder.buildParagraphs(
            data.session.transcript.orEmpty(),
            words
        )
        return buildString {
            appendLine("${data.course.name} — ${data.session.title}")
            appendLine("Date: $dateStr | Duration: ${FormatUtils.formatDuration(data.session.durationMs)}")
            appendLine()
            paragraphs.forEach { p ->
                if (words.isNotEmpty()) {
                    appendLine("[${FormatUtils.formatTimestamp(p.startSeconds)}]")
                }
                appendLine(p.text)
                appendLine()
            }
        }
    }

    fun buildSummaryMarkdown(data: SessionWithCourse, useJalali: Boolean): String {
        val dateStr = JalaliDateUtils.formatSessionDate(data.session.sessionDate, useJalali)
        return buildString {
            appendLine("# ${data.session.title}")
            appendLine("**Course:** ${data.course.name}  ")
            appendLine("**Date:** $dateStr  ")
            appendLine("**Duration:** ${FormatUtils.formatDuration(data.session.durationMs)}")
            appendLine()
            appendLine(data.session.summary.orEmpty())
        }
    }

    fun buildSrtSubtitles(transcript: String, words: List<WordAnnotation>): String {
        if (words.isEmpty()) {
            if (transcript.isBlank()) return ""
            return "1\n00:00:00,000 --> 00:00:10,000\n$transcript\n"
        }
        val sb = StringBuilder()
        var cueIndex = 1
        val cueWords = mutableListOf<WordAnnotation>()
        var charCount = 0

        fun flushCue() {
            if (cueWords.isEmpty()) return
            val start = FormatUtils.formatSrtTimestamp(cueWords.first().startSeconds)
            val end = FormatUtils.formatSrtTimestamp(
                cueWords.last().endSeconds.coerceAtLeast(cueWords.first().startSeconds + 0.5)
            )
            val line = cueWords.joinToString(" ") { it.text }.trim()
            sb.appendLine(cueIndex++)
            sb.appendLine("$start --> $end")
            sb.appendLine(line)
            sb.appendLine()
            cueWords.clear()
            charCount = 0
        }

        for (w in words) {
            if (cueWords.isNotEmpty()) {
                val pause = w.startSeconds - cueWords.last().endSeconds
                val cueDuration = w.endSeconds - cueWords.first().startSeconds
                if (pause > 0.8 || cueWords.size >= 9 || charCount + w.text.length > 48 || cueDuration > 5.0) {
                    flushCue()
                }
            }
            cueWords.add(w)
            charCount += w.text.length + 1
        }
        flushCue()
        return sb.toString()
    }

    /**
     * Generates a print-friendly A4 PDF with proper Persian/Arabic shaping and per-paragraph RTL/LTR bidi
     * via Android StaticLayout and bundled NotoSansArabic + Inter typefaces.
     */
    private fun writeSummaryPdf(
        data: SessionWithCourse,
        useJalali: Boolean,
        output: OutputStream
    ) {
        val pageWidth = 595   // A4 at 72 dpi
        val pageHeight = 842
        val marginX = 44f
        val marginTop = 48f
        val marginBottom = 48f
        val contentWidth = (pageWidth - 2 * marginX).toInt()

        val regularTypeface = Typeface.SANS_SERIF
        val boldTypeface = Typeface.DEFAULT_BOLD

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F766E")
            textSize = 18f
            typeface = boldTypeface
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#57534E")
            textSize = 10.5f
            typeface = regularTypeface
        }
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F766E")
            textSize = 13f
            typeface = boldTypeface
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1C1B17")
            textSize = 11f
            typeface = regularTypeface
        }
        val dividerPaint = Paint().apply {
            color = Color.parseColor("#E5DFD3")
            strokeWidth = 1f
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#78716C")
            textSize = 9f
            typeface = regularTypeface
            textAlign = Paint.Align.CENTER
        }

        val document = PdfDocument()
        var pageNumber = 1
        var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var y = marginTop

        fun finishCurrentPage() {
            canvas.drawText("LectureScribe · Page $pageNumber", pageWidth / 2f, pageHeight - 22f, footerPaint)
            document.finishPage(page)
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > pageHeight - marginBottom) {
                finishCurrentPage()
                pageNumber++
                page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                canvas = page.canvas
                y = marginTop
            }
        }

        fun drawParagraph(text: String, paint: TextPaint, extraSpacingBottom: Float = 6f) {
            val isRtl = BidiUtils.isRtlParagraph(text)
            val heuristic = if (isRtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(heuristic)
                .setLineSpacing(3f, 1.15f)
                .setIncludePad(false)
                .build()

            ensureSpace(layout.height + extraSpacingBottom)
            canvas.save()
            canvas.translate(marginX, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + extraSpacingBottom
        }

        val dateStr = JalaliDateUtils.formatSessionDate(data.session.sessionDate, useJalali)
        drawParagraph(data.session.title, titlePaint, 4f)
        drawParagraph("${data.course.name}  •  $dateStr  •  ${FormatUtils.formatDuration(data.session.durationMs)}", metaPaint, 10f)
        canvas.drawLine(marginX, y, pageWidth - marginX, y, dividerPaint)
        y += 14f

        val summaryLines = data.session.summary.orEmpty().ifBlank { data.session.transcript.orEmpty() }.lines()
        for (rawLine in summaryLines) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                y += 6f
                continue
            }
            val cleaned = line.replace("**", "")
            val isHeading = line.startsWith("#") || Regex("^[1-9]\\.\\s+").containsMatchIn(cleaned)
            if (isHeading) {
                y += 4f
                drawParagraph(cleaned.trimStart('#').trim(), headingPaint, 5f)
            } else {
                drawParagraph(cleaned, bodyPaint, 5f)
            }
        }

        finishCurrentPage()
        try {
            document.writeTo(output)
        } finally {
            document.close()
        }
    }
}
