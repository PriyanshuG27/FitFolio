package com.fitfolio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.navigation.FitFolioNavHost
import dagger.hilt.android.AndroidEntryPoint

/**
 * Single-activity Compose & Navigation 3 entry point.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FitFolioTheme {
                FitFolioNavHost()
            }
        }
    }
}
