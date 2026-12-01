package com.fitfolio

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
import dagger.hilt.android.AndroidEntryPoint

/**
 * Single-activity Compose & Navigation 3 entry point.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FitFolioThemePreferences.init(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            val themeMode by FitFolioThemePreferences.themeMode.collectAsStateWithLifecycle()
            val darkTheme = themeMode.isDarkActive()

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
                FitFolioNavHost()
            }
        }
    }
}
