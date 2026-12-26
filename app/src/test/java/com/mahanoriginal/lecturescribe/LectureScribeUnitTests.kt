package com.mahanoriginal.lecturescribe

import com.mahanoriginal.lecturescribe.data.remote.GeminiTranscribeClient
import com.mahanoriginal.lecturescribe.data.remote.StudyContentParser
import com.mahanoriginal.lecturescribe.util.JalaliDateUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LectureScribeUnitTests {

    @Test
    fun jalaliNowruzRoundTrip() {
        val j = JalaliDateUtils.gregorianToJalali(2025, 3, 21)
        assertEquals(1404, j.year)
        assertEquals(1, j.month)
        assertEquals(1, j.day)

        val g = JalaliDateUtils.jalaliToGregorian(1404, 1, 1)
        assertEquals(2025, g.year)
        assertEquals(3, g.monthValue)
        assertEquals(21, g.dayOfMonth)
    }

    @Test
    fun utf8ByteOffsetSlicingForPersian() {
        val json = Json { ignoreUnknownKeys = true }
        val client = GeminiTranscribeClient(OkHttpClient(), json)
        val persianText = "سلام دنیا"
        val utf8 = persianText.toByteArray(Charsets.UTF_8)
        val firstWordBytes = "سلام".toByteArray(Charsets.UTF_8).size
        val payload = """
            {
              "output_text": "$persianText",
              "annotations": [
                {"start_index": 0, "end_index": $firstWordBytes, "start_offset": "0.100s", "end_offset": "0.500s"}
              ]
            }
        """.trimIndent()
        val result = client.parseTranscriptionResponse(json.parseToJsonElement(payload).jsonObject)
        assertEquals(1, result.words.size)
        assertEquals("سلام", result.words.first().text)
        assertEquals(0.1, result.words.first().startSeconds, 0.001)
    }

    @Test
    fun studyParserExtractsGlossaryQuestionsAndFlashcards() {
        val sample = """
            1. TL;DR
            This lecture covers gradient descent.

            3. Key concepts & definitions
            - Learning Rate: Step size used during parameter updates.
            - Overfitting: Model memorizes training noise.

            8. Likely exam questions
            1. What happens when the learning rate is too high?
            Model Answer: Optimization diverges instead of converging.
        """.trimIndent()
        val study = StudyContentParser.parse(sample)
        assertEquals(2, study.glossary.size)
        assertEquals(1, study.examQuestions.size)
        assertEquals(3, study.flashcards.size)
        assertTrue(study.glossary.first().term == "Learning Rate")
    }
}
