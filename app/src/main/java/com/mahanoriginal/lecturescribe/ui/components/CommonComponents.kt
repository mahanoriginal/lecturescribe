package com.mahanoriginal.lecturescribe.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.mahanoriginal.lecturescribe.domain.model.FlashcardItem
import com.mahanoriginal.lecturescribe.domain.model.FlashcardStatus
import com.mahanoriginal.lecturescribe.domain.model.SessionStatus
import com.mahanoriginal.lecturescribe.ui.theme.AcademicAmber
import com.mahanoriginal.lecturescribe.ui.theme.AcademicAmberContainer
import com.mahanoriginal.lecturescribe.util.BidiUtils
import com.mahanoriginal.lecturescribe.util.JalaliDateUtils
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun StatusChip(status: SessionStatus, modifier: Modifier = Modifier) {
    val (label, containerColor, contentColor) = when (status) {
        SessionStatus.QUEUED -> Triple("Queued…", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        SessionStatus.EXTRACTING -> Triple("Extracting…", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        SessionStatus.UPLOADING -> Triple("Uploading…", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        SessionStatus.TRANSCRIBING -> Triple("Transcribing…", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        SessionStatus.SUMMARIZING -> Triple("Summarizing…", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        SessionStatus.DONE -> Triple("Done", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        SessionStatus.FAILED -> Triple("Failed", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        SessionStatus.INTERRUPTED -> Triple("Interrupted", AcademicAmberContainer, AcademicAmber)
    }
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Renders structured summary Markdown (headings, bullets, numbered lines, bold inline spans)
 * with automatic per-paragraph RTL/LTR direction detection for mixed Persian/English text.
 */
@Composable
fun MarkdownSummaryView(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val lines = remember(markdown) { markdown.lines() }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        lines.forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                return@forEach
            }
            val isRtl = BidiUtils.isRtlParagraph(trimmed)
            val textDir = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
            val align = if (isRtl) TextAlign.Right else TextAlign.Left

            val isHeading = trimmed.startsWith("#") || Regex("^(?:\\*\\*)?[1-9]\\.\\s+").containsMatchIn(trimmed)
            if (isHeading) {
                val headingText = trimmed.trimStart('#').replace("**", "").trim()
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = headingText,
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = MaterialTheme.colorScheme.primary,
                        textDirection = textDir
                    ),
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                val displayLine = when {
                    trimmed.startsWith("- ") -> "•  ${trimmed.removePrefix("- ")}"
                    trimmed.startsWith("* ") -> "•  ${trimmed.removePrefix("* ")}"
                    else -> trimmed
                }
                Text(
                    text = parseInlineBold(displayLine),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        textDirection = textDir
                    ),
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private fun parseInlineBold(text: String): AnnotatedString = buildAnnotatedString {
    var idx = 0
    while (idx < text.length) {
        val start = text.indexOf("**", idx)
        if (start < 0) {
            append(text.substring(idx))
            break
        }
        val end = text.indexOf("**", start + 2)
        if (end < 0) {
            append(text.substring(idx))
            break
        }
        append(text.substring(idx, start))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(text.substring(start + 2, end))
        }
        idx = end + 2
    }
}

/**
 * Bilingual Jalali (Persian Solar Hijri) + Gregorian Date Picker Dialog.
 * Stores and returns ISO yyyy-MM-dd while displaying Jalali by default.
 */
@Composable
fun JalaliDatePickerDialog(
    initialIsoDate: String,
    initialUseJalali: Boolean,
    onDismiss: () -> Unit,
    onDateSelected: (isoDate: String, useJalali: Boolean) -> Unit
) {
    val initialLocal = remember(initialIsoDate) {
        runCatching { LocalDate.parse(initialIsoDate) }.getOrElse { LocalDate.now() }
    }
    var useJalali by remember { mutableStateOf(initialUseJalali) }

    val initialJalali = remember(initialLocal) {
        JalaliDateUtils.gregorianToJalali(initialLocal.year, initialLocal.monthValue, initialLocal.dayOfMonth)
    }

    var jYear by remember { mutableIntStateOf(initialJalali.year) }
    var jMonth by remember { mutableIntStateOf(initialJalali.month) }
    var jDay by remember { mutableIntStateOf(initialJalali.day) }

    var gYear by remember { mutableIntStateOf(initialLocal.year) }
    var gMonth by remember { mutableIntStateOf(initialLocal.monthValue) }
    var gDay by remember { mutableIntStateOf(initialLocal.dayOfMonth) }

    fun syncToGregorian() {
        val clampedDay = jDay.coerceIn(1, JalaliDateUtils.daysInJalaliMonth(jYear, jMonth))
        val ld = JalaliDateUtils.jalaliToGregorian(jYear, jMonth, clampedDay)
        gYear = ld.year; gMonth = ld.monthValue; gDay = ld.dayOfMonth
    }

    fun syncToJalali() {
        val maxG = YearMonth.of(gYear, gMonth).lengthOfMonth()
        val j = JalaliDateUtils.gregorianToJalali(gYear, gMonth, gDay.coerceIn(1, maxG))
        jYear = j.year; jMonth = j.month; jDay = j.day
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Session Date", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = useJalali,
                        onClick = {
                            if (!useJalali) {
                                syncToJalali()
                                useJalali = true
                            }
                        },
                        label = { Text("شمسی") }
                    )
                    FilterChip(
                        selected = !useJalali,
                        onClick = {
                            if (useJalali) {
                                syncToGregorian()
                                useJalali = false
                            }
                        },
                        label = { Text("Greg") }
                    )
                }
            }
        },
        text = {
            val maxDays = if (useJalali) {
                JalaliDateUtils.daysInJalaliMonth(jYear, jMonth)
            } else {
                YearMonth.of(gYear, gMonth).lengthOfMonth()
            }
            val currentDay = if (useJalali) jDay.coerceIn(1, maxDays) else gDay.coerceIn(1, maxDays)
            val headerTitle = if (useJalali) {
                val mName = JalaliDateUtils.PERSIAN_MONTHS[jMonth - 1]
                JalaliDateUtils.toPersianDigits("$mName $jYear")
            } else {
                "${YearMonth.of(gYear, gMonth).month.name.lowercase().replaceFirstChar { it.uppercase() }} $gYear"
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        if (useJalali) {
                            if (jMonth == 1) { jMonth = 12; jYear-- } else jMonth--
                            jDay = jDay.coerceIn(1, JalaliDateUtils.daysInJalaliMonth(jYear, jMonth))
                        } else {
                            if (gMonth == 1) { gMonth = 12; gYear-- } else gMonth--
                            gDay = gDay.coerceIn(1, YearMonth.of(gYear, gMonth).lengthOfMonth())
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                    }
                    Text(headerTitle, style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = {
                        if (useJalali) {
                            if (jMonth == 12) { jMonth = 1; jYear++ } else jMonth++
                            jDay = jDay.coerceIn(1, JalaliDateUtils.daysInJalaliMonth(jYear, jMonth))
                        } else {
                            if (gMonth == 12) { gMonth = 1; gYear++ } else gMonth++
                            gDay = gDay.coerceIn(1, YearMonth.of(gYear, gMonth).lengthOfMonth())
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                    }
                }

                // 7-column day grid
                val rows = (1..maxDays).chunked(7)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    rows.forEach { week ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            week.forEach { day ->
                                val selected = day == currentDay
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clickable {
                                            if (useJalali) jDay = day else gDay = day
                                        },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (useJalali) JalaliDateUtils.toPersianDigits(day.toString()) else day.toString(),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                            repeat(7 - week.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val iso = if (useJalali) {
                    val clamped = jDay.coerceIn(1, JalaliDateUtils.daysInJalaliMonth(jYear, jMonth))
                    JalaliDateUtils.jalaliToGregorian(jYear, jMonth, clamped).toString()
                } else {
                    val clamped = gDay.coerceIn(1, YearMonth.of(gYear, gMonth).lengthOfMonth())
                    LocalDate.of(gYear, gMonth, clamped).toString()
                }
                onDateSelected(iso, useJalali)
            }) {
                Text("Select")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun FlashcardDeckView(
    cards: List<FlashcardItem>,
    statusMap: Map<Int, FlashcardStatus>,
    onMarkStatus: (cardIndex: Int, status: FlashcardStatus) -> Unit,
    modifier: Modifier = Modifier
) {
    if (cards.isEmpty()) return
    var currentIndex by remember(cards.size) { mutableIntStateOf(0) }
    var flipped by remember(currentIndex) { mutableStateOf(false) }

    val safeIndex = currentIndex.coerceIn(0, cards.lastIndex)
    val card = cards[safeIndex]
    val knownCount = cards.count { statusMap[it.index] == FlashcardStatus.KNOWN }
    val cardStatus = statusMap[card.index] ?: FlashcardStatus.UNSEEN

    val rotation by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = tween(durationMillis = 320),
        label = "flashcard_flip"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Card ${safeIndex + 1} of ${cards.size}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Known: $knownCount / ${cards.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 190.dp)
                .graphicsLayer {
                    rotationY = rotation
                    cameraDistance = 12f * density
                }
                .clickable { flipped = !flipped },
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                1.dp,
                when (cardStatus) {
                    FlashcardStatus.KNOWN -> MaterialTheme.colorScheme.primary
                    FlashcardStatus.UNKNOWN -> MaterialTheme.colorScheme.error
                    FlashcardStatus.UNSEEN -> MaterialTheme.colorScheme.outline
                }
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            val showingBack = rotation > 90f
            val displayText = if (showingBack) card.back else card.front
            val isRtl = BidiUtils.isRtlParagraph(displayText)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .graphicsLayer {
                        rotationY = if (showingBack) 180f else 0f
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = if (showingBack) "ANSWER · TAP TO FLIP" else "${card.category.uppercase()} · TAP TO FLIP",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = displayText,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (showingBack) FontWeight.Normal else FontWeight.SemiBold,
                        textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
                    ),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    onMarkStatus(card.index, FlashcardStatus.UNKNOWN)
                    if (safeIndex < cards.lastIndex) currentIndex++
                },
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Review again")
            }
            Button(
                onClick = {
                    onMarkStatus(card.index, FlashcardStatus.KNOWN)
                    if (safeIndex < cards.lastIndex) currentIndex++
                },
                modifier = Modifier.weight(1f).height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("I know this")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(
                onClick = { if (safeIndex > 0) currentIndex-- },
                enabled = safeIndex > 0
            ) {
                Text("Previous")
            }
            TextButton(
                onClick = { if (safeIndex < cards.lastIndex) currentIndex++ },
                enabled = safeIndex < cards.lastIndex
            ) {
                Text("Next")
            }
        }
    }
}
