package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.auth.DeepLinkAuthHandler
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.ThemeMode
import com.example.ui.navigation.MainAppNavigation
import com.example.ui.more.AppUpdateStartupPrompt
import kotlinx.coroutines.flow.MutableSharedFlow
import com.example.ui.theme.StudentManagerTheme

class MainActivity : ComponentActivity() {
    private val notificationNavigationIntents = MutableSharedFlow<Intent>(replay = 1, extraBufferCapacity = 1)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (BuildConfig.DEBUG) {
            Log.d("MainActivity", "Notification permission granted: $granted")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        handleAuthIntent(intent)
        forwardNotificationNavigation(intent)

        setContent {
            val themeMode by RepositoryProvider.settingsRepository.getThemeMode()
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)

            StudentManagerTheme(themeMode = themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MainAppNavigation(incomingNotificationIntents = notificationNavigationIntents)
                    AppUpdateStartupPrompt()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthIntent(intent)
        forwardNotificationNavigation(intent)
    }

    private fun forwardNotificationNavigation(incomingIntent: Intent?) {
        val source = incomingIntent ?: return
        val uri = source.data
            ?: source.getStringExtra("deep_link")?.let(Uri::parse)
            ?: source.getStringExtra("fcm_deep_link")?.let(Uri::parse)
            ?: (if (source.getStringExtra("fcm_screen") == "lesson_calendar") Uri.parse("madar://teacher/lessons") else null)
            ?: return
        if (uri.scheme != "madar" || uri.host != "teacher") return
        if (uri.pathSegments.firstOrNull() !in setOf("messages", "lessons")) return
        notificationNavigationIntents.tryEmit(Intent(source).apply { data = uri })
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun handleAuthIntent(intent: Intent?) {
        val uri = intent?.data
        if (uri != null) {
            try {
                if (BuildConfig.DEBUG) Log.d("MainActivity", "Handling deep link URI: $uri")
                DeepLinkAuthHandler.handleUri(uri)
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) Log.e("MainActivity", "Failed to handle deep link: ${e.message}", e)
            }
        }
    }
}
