package com.fitfolio.core.ui.theme

import android.content.Context
import androidx.core.content.edit
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.fitfolio.core.database.storage.StoragePaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Editorial appearance modes. Defaults to [EDITORIAL_LIGHT] ("Atelier Linen") so
 * garment photography and cutouts always read on a warm studio canvas rather than dark gray.
 */
enum class FitFolioThemeMode(val storageKey: String, val label: String) {
    EDITORIAL_LIGHT("editorial_light", "Atelier Light"),
    WARM_ESPRESSO("warm_espresso", "Warm Espresso"),
    SYSTEM("system", "Follow System"),
    ;

    companion object {
        fun fromKey(raw: String?): FitFolioThemeMode =
            entries.firstOrNull { it.storageKey == raw } ?: EDITORIAL_LIGHT
    }
}

/**
 * Lookbook card stage rendering mode persisted alongside theme mode.
 */
enum class DisplayStageMode(val storageKey: String, val label: String) {
    FLAT_LAY("flat_lay", "Flat-Lay"),
    MANNEQUIN("mannequin", "Mannequin"),
    ;

    companion object {
        fun fromKey(raw: String?): DisplayStageMode =
            entries.firstOrNull { it.storageKey == raw } ?: FLAT_LAY
    }
}

/**
 * Lightweight persisted theme preference store for FitFolio's root activity and Settings UI.
 */
object FitFolioThemePreferences {
    private const val PREFS_NAME = "fitfolio_ui_prefs"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_DISPLAY_STAGE_MODE = "display_stage_mode"
    private const val KEY_MANNEQUIN_ENABLED = "mannequin_enabled"

    private val _themeMode = MutableStateFlow(FitFolioThemeMode.EDITORIAL_LIGHT)
    val themeMode: StateFlow<FitFolioThemeMode> = _themeMode.asStateFlow()

    private val _displayStageMode = MutableStateFlow(DisplayStageMode.FLAT_LAY)
    val displayStageMode: StateFlow<DisplayStageMode> = _displayStageMode.asStateFlow()

    private val _mannequinEnabled = MutableStateFlow(false)
    val mannequinEnabled: StateFlow<Boolean> = _mannequinEnabled.asStateFlow()

    fun init(context: Context) {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _themeMode.value = FitFolioThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, null))
        _displayStageMode.value = DisplayStageMode.fromKey(prefs.getString(KEY_DISPLAY_STAGE_MODE, null))
        _mannequinEnabled.value = prefs.getBoolean(KEY_MANNEQUIN_ENABLED, false)
    }

    fun setThemeMode(context: Context, mode: FitFolioThemeMode) {
        _themeMode.value = mode
        (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_THEME_MODE, mode.storageKey)
            }
    }

    fun setDisplayStageMode(context: Context, mode: DisplayStageMode) {
        _displayStageMode.value = mode
        (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_DISPLAY_STAGE_MODE, mode.storageKey)
            }
    }

    fun setMannequinEnabled(context: Context, enabled: Boolean) {
        _mannequinEnabled.value = enabled
        (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_MANNEQUIN_ENABLED, enabled)
                if (!enabled) {
                    _displayStageMode.value = DisplayStageMode.FLAT_LAY
                    putString(KEY_DISPLAY_STAGE_MODE, DisplayStageMode.FLAT_LAY.storageKey)
                }
            }
    }
}

private val FitFolioLightColors = lightColorScheme(
    primary = Color(0xFF1F1B17),
    onPrimary = Color(0xFFFAF7F2),
    primaryContainer = Color(0xFFEBE4DA),
    onPrimaryContainer = Color(0xFF1F1B17),
    secondary = Color(0xFF5C5248),
    onSecondary = Color(0xFFFAF7F2),
    secondaryContainer = Color(0xFFEDE6DC),
    onSecondaryContainer = Color(0xFF28221C),
    tertiary = Color(0xFF8C6F56),
    onTertiary = Color(0xFFFDFBF8),
    tertiaryContainer = Color(0xFFF1E6DA),
    onTertiaryContainer = Color(0xFF473322),
    background = Color(0xFFF5F0E8),
    onBackground = Color(0xFF1B1815),
    surface = Color(0xFFF5F0E8),
    onSurface = Color(0xFF1B1815),
    surfaceContainerLowest = Color(0xFFFDFBF8),
    surfaceContainerLow = Color(0xFFF4EFE8),
    surfaceContainer = Color(0xFFEFEAE2),
    surfaceContainerHigh = Color(0xFFE6DFD4),
    surfaceContainerHighest = Color(0xFFDCD3C5),
    surfaceVariant = Color(0xFFEFEAE2),
    onSurfaceVariant = Color(0xFF645C53),
    outline = Color(0xFFC8BEB0),
    outlineVariant = Color(0xFFE3DCD1),
    error = Color(0xFFA63A2B),
    onError = Color(0xFFFDFBF8),
    errorContainer = Color(0xFFF7E4E0),
    onErrorContainer = Color(0xFF6B1E14),
)

private val FitFolioDarkColors = darkColorScheme(
    primary = Color(0xFFF3ECE2),
    onPrimary = Color(0xFF1A1613),
    primaryContainer = Color(0xFF342C25),
    onPrimaryContainer = Color(0xFFF5EFE6),
    secondary = Color(0xFFC9BBA9),
    onSecondary = Color(0xFF1A1613),
    secondaryContainer = Color(0xFF2D2721),
    onSecondaryContainer = Color(0xFFEDE5DA),
    tertiary = Color(0xFFC7A88B),
    onTertiary = Color(0xFF281C12),
    tertiaryContainer = Color(0xFF3E3024),
    onTertiaryContainer = Color(0xFFF2E3D3),
    background = Color(0xFF161311),
    onBackground = Color(0xFFF3ECE2),
    surface = Color(0xFF161311),
    onSurface = Color(0xFFF3ECE2),
    surfaceContainerLowest = Color(0xFF120F0D),
    surfaceContainerLow = Color(0xFF1D1916),
    surfaceContainer = Color(0xFF231E1A),
    surfaceContainerHigh = Color(0xFF2D2721),
    surfaceContainerHighest = Color(0xFF37302A),
    surfaceVariant = Color(0xFF231E1A),
    onSurfaceVariant = Color(0xFFBBAFA2),
    outline = Color(0xFF574D43),
    outlineVariant = Color(0xFF38312A),
    error = Color(0xFFE9968A),
    onError = Color(0xFF47120B),
    errorContainer = Color(0xFF632118),
    onErrorContainer = Color(0xFFFADBD6),
)

val FitFolioShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Semantic wardrobe tokens designed around warm neutral oat/obsidian cutout stages
 * (`#EFEAE2` / `#221E1A`) so garment colors remain perceptually true without color cast.
 */
@Immutable
data class FitFolioSemanticColors(
    val cutoutStage: Color,
    val cutoutBorder: Color,
    val studioCard: Color,
    val bronzeAccent: Color,
    val onBronzeAccent: Color,
    val bronzeSoft: Color,
    val scorePositiveContainer: Color,
    val scorePositiveContent: Color,
    val untriedBadgeContainer: Color,
    val untriedBadgeContent: Color,
    val laundryContainer: Color,
    val laundryContent: Color,
)

private val LightSemanticColors = FitFolioSemanticColors(
    cutoutStage = Color(0xFFEFEAE2),
    cutoutBorder = Color(0xFFE3DCD0),
    studioCard = Color(0xFFFDFBF8),
    bronzeAccent = Color(0xFF8C6F56),
    onBronzeAccent = Color(0xFFFDFBF8),
    bronzeSoft = Color(0xFFEFE4D7),
    scorePositiveContainer = Color(0xFFE3EDE4),
    scorePositiveContent = Color(0xFF214A2E),
    untriedBadgeContainer = Color(0xFFE6EDF3),
    untriedBadgeContent = Color(0xFF26425E),
    laundryContainer = Color(0xFFF4E8D4),
    laundryContent = Color(0xFF7A4B15),
)

private val DarkSemanticColors = FitFolioSemanticColors(
    cutoutStage = Color(0xFF29231E),
    cutoutBorder = Color(0xFF3D342C),
    studioCard = Color(0xFF221D19),
    bronzeAccent = Color(0xFFC7A88B),
    onBronzeAccent = Color(0xFF1F1812),
    bronzeSoft = Color(0xFF3A2E23),
    scorePositiveContainer = Color(0xFF1E3824),
    scorePositiveContent = Color(0xFFBCE0C2),
    untriedBadgeContainer = Color(0xFF1D3042),
    untriedBadgeContent = Color(0xFFCBE0F5),
    laundryContainer = Color(0xFF473116),
    laundryContent = Color(0xFFF4D9B0),
)

val LocalFitFolioSemanticColors = staticCompositionLocalOf { LightSemanticColors }

/**
 * CompositionLocal providing app-private `filesDir/cutouts/` directory for safe cutout rendering.
 */
val LocalCutoutsDir = staticCompositionLocalOf<File?> { null }

/**
 * Resolves the active private cutouts directory from [LocalCutoutsDir] or [StoragePaths].
 */
@Composable
fun rememberCutoutsDir(): File {
    val provided = LocalCutoutsDir.current
    if (provided != null) return provided
    val context = LocalContext.current
    return StoragePaths.fromContext(context).cutoutsDir
}

object FitFolioThemeTokens {
    val semantic: FitFolioSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalFitFolioSemanticColors.current
}

/**
 * Resolves whether dark mode is active for a given [FitFolioThemeMode].
 */
@Composable
fun FitFolioThemeMode.isDarkActive(): Boolean = when (this) {
    FitFolioThemeMode.EDITORIAL_LIGHT -> false
    FitFolioThemeMode.WARM_ESPRESSO -> true
    FitFolioThemeMode.SYSTEM -> isSystemInDarkTheme()
}

/**
 * Warm editorial Material 3 Expressive theme for FitFolio ("Atelier Linen" light / "Warm Espresso" dark).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FitFolioTheme(
    darkTheme: Boolean = false,
    cutoutsDir: File? = null,
    content: @Composable () -> Unit,
) {
    val semantic = if (darkTheme) DarkSemanticColors else LightSemanticColors
    CompositionLocalProvider(
        LocalFitFolioSemanticColors provides semantic,
        LocalCutoutsDir provides cutoutsDir,
    ) {
        MaterialExpressiveTheme(
            colorScheme = if (darkTheme) FitFolioDarkColors else FitFolioLightColors,
            typography = FitFolioTypography,
            shapes = FitFolioShapes,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
