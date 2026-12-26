package com.mahanoriginal.lecturescribe.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mahanoriginal.lecturescribe.domain.model.SessionStatus
import com.mahanoriginal.lecturescribe.export.ExportFormat
import com.mahanoriginal.lecturescribe.export.SessionExporter
import com.mahanoriginal.lecturescribe.ui.components.FlashcardDeckView
import com.mahanoriginal.lecturescribe.ui.components.JalaliDatePickerDialog
import com.mahanoriginal.lecturescribe.ui.components.MarkdownSummaryView
import com.mahanoriginal.lecturescribe.ui.components.StatusChip
import com.mahanoriginal.lecturescribe.ui.viewmodel.SessionDetailViewModel
import com.mahanoriginal.lecturescribe.util.BidiUtils
import com.mahanoriginal.lecturescribe.util.FormatUtils
import com.mahanoriginal.lecturescribe.util.JalaliDateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    viewModel: SessionDetailViewModel,
    exporter: SessionExporter,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var pendingSafFormat by remember { mutableStateOf<ExportFormat?>(null) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val format = pendingSafFormat
        val data = state.data
        if (uri != null && format != null && data != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        exporter.writeToUri(uri, data, state.words, format, state.useJalaliDate)
                    }
                }.onSuccess {
                    snackbarHostState.showSnackbar("Saved ${format.label}")
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: "Export failed")
                }
            }
        }
        pendingSafFormat = null
    }

    if (showDeleteConfirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete this session?") },
            text = { Text("Transcript, summary and flashcards will be permanently deleted.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteSession { onBack() }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    val sessionData = state.data
    val status = sessionData?.session?.status?.let {
        runCatching { SessionStatus.valueOf(it) }.getOrDefault(SessionStatus.DONE)
    } ?: SessionStatus.QUEUED

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = sessionData?.session?.title ?: "Lecture",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (sessionData != null) {
                            val dateStr = JalaliDateUtils.formatSessionDate(
                                sessionData.session.sessionDate,
                                state.useJalaliDate
                            )
                            Text(
                                text = "${sessionData.course.name} • $dateStr",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (sessionData != null) {
                        IconButton(onClick = { showDatePicker = true }) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = "Edit date")
                        }
                        IconButton(onClick = { showExportSheet = true }) {
                            Icon(Icons.Default.Share, contentDescription = "Export")
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete session", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        if (sessionData == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Loading session…")
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Active progress or failure/interrupted banner
            if (status.isActive()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.progress?.message ?: "Processing lecture…",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { viewModel.cancelProcessing(context) }) {
                                Text("Cancel")
                            }
                        }
                        val frac = state.progress?.fraction
                        if (frac != null) {
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            } else if (status == SessionStatus.FAILED || status == SessionStatus.INTERRUPTED) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusChip(status = status)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = sessionData.session.errorMessage ?: "Processing did not complete.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.retryOrResume(context) }) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (!sessionData.session.interactionId.isNullOrBlank()) "Resume Polling" else "Retry")
                            }
                            if (sessionData.session.errorMessage?.contains("API key", ignoreCase = true) == true) {
                                OutlinedButton(onClick = onOpenSettings) {
                                    Text("Open Settings")
                                }
                            }
                        }
                    }
                }
            }

            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Summary") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Transcript") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Study") })
            }

            when (selectedTab) {
                0 -> SummaryTab(
                    summary = sessionData.session.summary,
                    hasTranscript = !sessionData.session.transcript.isNullOrBlank(),
                    isActive = status.isActive(),
                    onSummarizeNow = { viewModel.summarizeNow(context) }
                )
                1 -> TranscriptTab(
                    paragraphs = state.paragraphs,
                    fullTranscript = sessionData.session.transcript.orEmpty(),
                    fontSizeSp = state.transcriptFontSizeSp,
                    onAdjustFont = viewModel::adjustFontSize,
                    onCopyAll = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Transcript", sessionData.session.transcript.orEmpty()))
                        scope.launch { snackbarHostState.showSnackbar("Transcript copied") }
                    }
                )
                2 -> StudyTab(
                    studyContent = state.studyContent,
                    flashcardStates = state.flashcardStates,
                    onMarkFlashcard = viewModel::markFlashcard
                )
            }
        }
    }

    if (showExportSheet && sessionData != null) {
        ModalBottomSheet(onDismissRequest = { showExportSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Export Session", style = MaterialTheme.typography.titleLarge)
                ExportFormat.entries.forEach { format ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(format.label, style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IconButton(onClick = {
                                    showExportSheet = false
                                    scope.launch {
                                        runCatching {
                                            withContext(Dispatchers.IO) {
                                                exporter.writeToCacheAndBuildShareIntent(
                                                    sessionData,
                                                    state.words,
                                                    format,
                                                    state.useJalaliDate
                                                )
                                            }
                                        }.onSuccess { intent ->
                                            context.startActivity(Intent.createChooser(intent, "Share ${format.label}"))
                                        }.onFailure { err ->
                                            snackbarHostState.showSnackbar(err.message ?: "Share failed")
                                        }
                                    }
                                }) {
                                    Icon(Icons.Default.Share, contentDescription = "Share ${format.label}")
                                }
                                IconButton(onClick = {
                                    showExportSheet = false
                                    pendingSafFormat = format
                                    safLauncher.launch(exporter.suggestedFileName(sessionData, format))
                                }) {
                                    Icon(Icons.Default.Download, contentDescription = "Save ${format.label}")
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showDatePicker && sessionData != null) {
        JalaliDatePickerDialog(
            initialIsoDate = sessionData.session.sessionDate,
            initialUseJalali = state.useJalaliDate,
            onDismiss = { showDatePicker = false },
            onDateSelected = { iso, useJalali ->
                viewModel.updateSessionDate(iso, useJalali)
                showDatePicker = false
            }
        )
    }
}

@Composable
private fun SummaryTab(
    summary: String?,
    hasTranscript: Boolean,
    isActive: Boolean,
    onSummarizeNow: () -> Unit
) {
    if (summary.isNullOrBlank()) {
        Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (isActive) "Summary will appear here when ready." else "No summary generated yet.",
                    style = MaterialTheme.typography.titleMedium
                )
                if (hasTranscript && !isActive) {
                    Button(onClick = onSummarizeNow) {
                        Text("Generate Summary with Flash-Lite")
                    }
                }
            }
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    MarkdownSummaryView(
                        markdown = summary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TranscriptTab(
    paragraphs: List<com.mahanoriginal.lecturescribe.domain.model.TranscriptParagraph>,
    fullTranscript: String,
    fontSizeSp: Float,
    onAdjustFont: (Float) -> Unit,
    onCopyAll: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var revealedTimestampIdx by remember { mutableStateOf<Int?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search transcript…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { onAdjustFont(-2f) }) { Text("A-") }
            TextButton(onClick = { onAdjustFont(2f) }) { Text("A+") }
            IconButton(onClick = onCopyAll, enabled = fullTranscript.isNotBlank()) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy all")
            }
        }

        if (paragraphs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Transcript not available yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val query = searchQuery.trim()
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(paragraphs, key = { it.index }) { para ->
                    val isRtl = BidiUtils.isRtlParagraph(para.text)
                    val showTs = revealedTimestampIdx == para.index
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                revealedTimestampIdx = if (showTs) null else para.index
                            },
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (showTs) {
                                Text(
                                    text = buildString {
                                        append(FormatUtils.formatTimestamp(para.startSeconds))
                                        if (para.endSeconds > para.startSeconds) {
                                            append(" – ")
                                            append(FormatUtils.formatTimestamp(para.endSeconds))
                                        }
                                        para.speaker?.let { append("  •  $it") }
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = highlightMatches(para.text, query, MaterialTheme.colorScheme.primaryContainer),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = (fontSizeSp * 1.55f).sp,
                                    textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
                                ),
                                textAlign = if (isRtl) TextAlign.Right else TextAlign.Left,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun highlightMatches(text: String, query: String, highlightColor: Color) = buildAnnotatedString {
    if (query.isEmpty()) {
        append(text)
        return@buildAnnotatedString
    }
    var start = 0
    val lowerText = text.lowercase()
    val lowerQuery = query.lowercase()
    while (start < text.length) {
        val idx = lowerText.indexOf(lowerQuery, start)
        if (idx < 0) {
            append(text.substring(start))
            break
        }
        append(text.substring(start, idx))
        withStyle(SpanStyle(background = highlightColor, fontWeight = FontWeight.Bold)) {
            append(text.substring(idx, idx + query.length))
        }
        start = idx + query.length
    }
}

@Composable
private fun StudyTab(
    studyContent: com.mahanoriginal.lecturescribe.domain.model.StudyContent,
    flashcardStates: Map<Int, com.mahanoriginal.lecturescribe.domain.model.FlashcardStatus>,
    onMarkFlashcard: (Int, com.mahanoriginal.lecturescribe.domain.model.FlashcardStatus) -> Unit
) {
    val revealedAnswers = remember { mutableStateMapOf<Int, Boolean>() }

    if (studyContent.glossary.isEmpty() && studyContent.examQuestions.isEmpty() && studyContent.flashcards.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "Study tools (glossary, exam questions, flashcards) appear automatically once a summary is generated.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (studyContent.flashcards.isNotEmpty()) {
            item {
                Text("Flashcards", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(8.dp))
                FlashcardDeckView(
                    cards = studyContent.flashcards,
                    statusMap = flashcardStates,
                    onMarkStatus = onMarkFlashcard
                )
            }
        }

        if (studyContent.examQuestions.isNotEmpty()) {
            item {
                Text("Likely Exam Questions", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            }
            items(studyContent.examQuestions.indices.toList()) { idx ->
                val eq = studyContent.examQuestions[idx]
                val revealed = revealedAnswers[idx] == true
                val qRtl = BidiUtils.isRtlParagraph(eq.question)
                val aRtl = BidiUtils.isRtlParagraph(eq.answer)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { revealedAnswers[idx] = !revealed },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${idx + 1}. ${eq.question}",
                            style = MaterialTheme.typography.titleMedium.copy(
                                textDirection = if (qRtl) TextDirection.Rtl else TextDirection.Ltr
                            ),
                            textAlign = if (qRtl) TextAlign.Right else TextAlign.Left,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (revealed) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = eq.answer,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        textDirection = if (aRtl) TextDirection.Rtl else TextDirection.Ltr
                                    ),
                                    textAlign = if (aRtl) TextAlign.Right else TextAlign.Left,
                                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                                )
                            }
                        } else {
                            Text(
                                text = "Tap to reveal model answer",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        if (studyContent.glossary.isNotEmpty()) {
            item {
                Text("Key Terms Glossary", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            }
            items(studyContent.glossary) { item ->
                val rtl = BidiUtils.isRtlParagraph(item.definition)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = item.term,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = item.definition,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr
                            ),
                            textAlign = if (rtl) TextAlign.Right else TextAlign.Left,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
