package com.mahanoriginal.lecturescribe.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mahanoriginal.lecturescribe.domain.model.LanguageHint
import com.mahanoriginal.lecturescribe.ui.components.JalaliDatePickerDialog
import com.mahanoriginal.lecturescribe.ui.viewmodel.NewSessionViewModel
import com.mahanoriginal.lecturescribe.util.FormatUtils
import com.mahanoriginal.lecturescribe.util.JalaliDateUtils

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewSessionScreen(
    viewModel: NewSessionViewModel,
    initialSharedUri: Uri?,
    onClearSharedUri: () -> Unit,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onSessionStarted: (Long) -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showDatePicker by remember { mutableStateOf(false) }
    var courseDropdownExpanded by remember { mutableStateOf(false) }
    var showNewCourseDialog by remember { mutableStateOf(false) }
    var newCourseName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.refreshApiKeyStatus()
    }

    LaunchedEffect(initialSharedUri) {
        if (initialSharedUri != null) {
            viewModel.onFilePicked(initialSharedUri)
            onClearSharedUri()
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.onFilePicked(uri)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("New Lecture Session") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!state.hasApiKey) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSettings() },
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Gemini API key required. Tap here to add it in Settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // File picker card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        filePickerLauncher.launch(arrayOf("audio/*", "video/*"))
                    },
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.AudioFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        if (state.isInspectingFile) {
                            Text("Reading file metadata…", style = MaterialTheme.typography.titleMedium)
                        } else if (state.fileInfo != null) {
                            val info = state.fileInfo!!
                            Text(info.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${FormatUtils.formatDuration(info.durationMs)}  •  ${FormatUtils.formatFileSize(info.sizeBytes)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (info.needsExtractionOrTranscode) {
                                Text(
                                    text = "Will extract/convert audio on-device before upload",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (info.durationMs > 20L * 60L * 1000L) {
                                Text(
                                    text = "Long lecture (>20m): uses background transcription mode",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            Text("Select Audio or Video File", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "MP3, MP4, M4A, WAV, OGG, OPUS, AAC, FLAC, WebM, AMR",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            state.fileError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // Course selector + add new
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExposedDropdownMenuBox(
                    expanded = courseDropdownExpanded,
                    onExpandedChange = { courseDropdownExpanded = it },
                    modifier = Modifier.weight(1f)
                ) {
                    OutlinedTextField(
                        value = state.selectedCourse?.name ?: "Select or add a course",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Course") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = courseDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = courseDropdownExpanded,
                        onDismissRequest = { courseDropdownExpanded = false }
                    ) {
                        state.courses.forEach { course ->
                            DropdownMenuItem(
                                text = { Text(course.name) },
                                onClick = {
                                    viewModel.onSelectCourse(course)
                                    courseDropdownExpanded = false
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("+ Add new course") },
                            onClick = {
                                courseDropdownExpanded = false
                                showNewCourseDialog = true
                            }
                        )
                    }
                }

                OutlinedButton(
                    onClick = { showNewCourseDialog = true },
                    modifier = Modifier.height(54.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add course")
                }
            }

            // Title
            OutlinedTextField(
                value = state.title,
                onValueChange = viewModel::onTitleChange,
                label = { Text("Session Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Date Picker row
            OutlinedTextField(
                value = JalaliDateUtils.formatSessionDate(state.sessionDateIso, state.useJalaliDate),
                onValueChange = {},
                readOnly = true,
                label = { Text(if (state.useJalaliDate) "Session Date (Jalali / شمسی)" else "Session Date (Gregorian)") },
                trailingIcon = {
                    IconButton(onClick = { showDatePicker = true }) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = "Pick date")
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showDatePicker = true }
            )

            // Language Hint
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Lecture Language Hint", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LanguageHint.entries.forEach { hint ->
                        FilterChip(
                            selected = state.languageHint == hint,
                            onClick = { viewModel.onLanguageHintChange(hint) },
                            label = { Text(hint.label) }
                        )
                    }
                }
            }

            // Custom vocabulary (remembered per course)
            OutlinedTextField(
                value = state.customVocabulary,
                onValueChange = viewModel::onVocabularyChange,
                label = { Text("Course Vocabulary (optional, comma-separated)") },
                placeholder = { Text("e.g. eigenvalue, همگرایی, backpropagation") },
                supportingText = { Text("Remembered per course (up to 1,000 terms).") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Primary + Secondary action buttons
            Button(
                onClick = {
                    viewModel.submitSession(context, summarizeAfter = true, onCreated = onSessionStarted)
                },
                enabled = state.fileInfo != null && !state.isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (state.isSubmitting) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                } else {
                    Text("Transcribe + Summarize", style = MaterialTheme.typography.titleMedium)
                }
            }

            OutlinedButton(
                onClick = {
                    viewModel.submitSession(context, summarizeAfter = false, onCreated = onSessionStarted)
                },
                enabled = state.fileInfo != null && !state.isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Transcribe Only")
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showDatePicker) {
        JalaliDatePickerDialog(
            initialIsoDate = state.sessionDateIso,
            initialUseJalali = state.useJalaliDate,
            onDismiss = { showDatePicker = false },
            onDateSelected = { iso, useJalali ->
                viewModel.onDateSelected(iso, useJalali)
                showDatePicker = false
            }
        )
    }

    if (showNewCourseDialog) {
        AlertDialog(
            onDismissRequest = { showNewCourseDialog = false },
            title = { Text("New Course") },
            text = {
                OutlinedTextField(
                    value = newCourseName,
                    onValueChange = { newCourseName = it },
                    label = { Text("Course Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.onCreateCourse(newCourseName)
                    newCourseName = ""
                    showNewCourseDialog = false
                }) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewCourseDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
