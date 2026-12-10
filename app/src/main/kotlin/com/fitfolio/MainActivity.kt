package com.fitfolio

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.FitFolioThemePreferences
import com.fitfolio.core.ui.theme.isDarkActive
import com.fitfolio.navigation.FitFolioNavHost
import com.fitfolio.share.ShareSheetUriExtractor
import com.fitfolio.share.SharedImageImportEvent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Single-activity Compose & Navigation 3 entry point.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val pendingSharedImport = MutableStateFlow<SharedImageImportEvent?>(null)
    private var shareEventSequence: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FitFolioThemePreferences.init(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        if (savedInstanceState == null) {
            handleIncomingShareIntent(intent)
        }
        setContent {
            val themeMode by FitFolioThemePreferences.themeMode.collectAsStateWithLifecycle()
            val darkTheme = themeMode.isDarkActive()
            val sharedImportEvent by pendingSharedImport.collectAsStateWithLifecycle()

            LaunchedEffect(darkTheme) {
                if (darkTheme) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                    )
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                    )
                }
            }

            FitFolioTheme(darkTheme = darkTheme) {
                FitFolioNavHost(
                    sharedImageImportEvent = sharedImportEvent,
                    onConsumeSharedImageImport = { consumedEventId ->
                        if (pendingSharedImport.value?.eventId == consumedEventId) {
                            pendingSharedImport.value = null
                        }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    internal fun handleIncomingShareIntent(incomingIntent: Intent?) {
        val extraction = ShareSheetUriExtractor.extract(incomingIntent)
        if (extraction.acceptedContentUris.isNotEmpty()) {
            shareEventSequence += 1L
            pendingSharedImport.value = SharedImageImportEvent(
                eventId = shareEventSequence,
                uris = extraction.acceptedContentUris,
            )
        }
    }

    internal fun currentPendingSharedImport(): SharedImageImportEvent? = pendingSharedImport.value
}
