package com.mahanoriginal.lecturescribe

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mahanoriginal.lecturescribe.domain.model.UserSettings
import com.mahanoriginal.lecturescribe.service.TranscriptionForegroundService
import com.mahanoriginal.lecturescribe.ui.screens.LibraryScreen
import com.mahanoriginal.lecturescribe.ui.screens.NewSessionScreen
import com.mahanoriginal.lecturescribe.ui.screens.SessionDetailScreen
import com.mahanoriginal.lecturescribe.ui.screens.SettingsScreen
import com.mahanoriginal.lecturescribe.ui.theme.LectureScribeTheme
import com.mahanoriginal.lecturescribe.ui.viewmodel.LibraryViewModel
import com.mahanoriginal.lecturescribe.ui.viewmodel.NewSessionViewModel
import com.mahanoriginal.lecturescribe.ui.viewmodel.SessionDetailViewModel
import com.mahanoriginal.lecturescribe.ui.viewmodel.SettingsViewModel
import com.mahanoriginal.lecturescribe.ui.viewmodel.SimpleViewModelFactory

class MainActivity : ComponentActivity() {

    private val incomingSharedUri = mutableStateOf<Uri?>(null)
    private val incomingSessionId = mutableStateOf<Long?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Foreground service still runs even if user declines notification */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        handleIncomingIntent(intent)

        val container = (application as LectureScribeApp).container

        setContent {
            val settings by container.settingsDataStore.settingsFlow
                .collectAsStateWithLifecycle(initialValue = UserSettings())

            LectureScribeTheme(themeMode = settings.themeMode) {
                val navController = rememberNavController()
                val sharedUri by incomingSharedUri
                val openSessionId by incomingSessionId

                LaunchedEffect(sharedUri) {
                    if (sharedUri != null) {
                        navController.navigate("new_session") {
                            launchSingleTop = true
                        }
                    }
                }

                LaunchedEffect(openSessionId) {
                    val sid = openSessionId
                    if (sid != null && sid > 0L) {
                        incomingSessionId.value = null
                        navController.navigate("detail/$sid") {
                            launchSingleTop = true
                        }
                    }
                }

                NavHost(navController = navController, startDestination = "library") {
                    composable("library") {
                        val vm: LibraryViewModel = viewModel(
                            factory = SimpleViewModelFactory { LibraryViewModel(container) }
                        )
                        LibraryScreen(
                            viewModel = vm,
                            onOpenNewSession = { navController.navigate("new_session") },
                            onOpenSession = { id -> navController.navigate("detail/$id") },
                            onOpenSettings = { navController.navigate("settings") }
                        )
                    }

                    composable("new_session") {
                        val vm: NewSessionViewModel = viewModel(
                            factory = SimpleViewModelFactory { NewSessionViewModel(container) }
                        )
                        NewSessionScreen(
                            viewModel = vm,
                            initialSharedUri = sharedUri,
                            onClearSharedUri = { incomingSharedUri.value = null },
                            onBack = { navController.popBackStack() },
                            onOpenSettings = { navController.navigate("settings") },
                            onSessionStarted = { sessionId ->
                                navController.navigate("detail/$sessionId") {
                                    popUpTo("library")
                                }
                            }
                        )
                    }

                    composable(
                        route = "detail/{sessionId}",
                        arguments = listOf(navArgument("sessionId") { type = NavType.LongType })
                    ) { backStackEntry ->
                        val sessionId = backStackEntry.arguments?.getLong("sessionId") ?: return@composable
                        val vm: SessionDetailViewModel = viewModel(
                            key = "detail_$sessionId",
                            factory = SimpleViewModelFactory { SessionDetailViewModel(sessionId, container) }
                        )
                        SessionDetailScreen(
                            viewModel = vm,
                            exporter = container.sessionExporter,
                            onBack = { navController.popBackStack() },
                            onOpenSettings = { navController.navigate("settings") }
                        )
                    }

                    composable("settings") {
                        val vm: SettingsViewModel = viewModel(
                            factory = SimpleViewModelFactory { SettingsViewModel(container) }
                        )
                        SettingsScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val sessionIdFromNotif = intent.getLongExtra(TranscriptionForegroundService.EXTRA_SESSION_ID, -1L)
        if (sessionIdFromNotif > 0L) {
            incomingSessionId.value = sessionIdFromNotif
            return
        }

        val uri: Uri? = when (intent.action) {
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }

        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            incomingSharedUri.value = uri
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
