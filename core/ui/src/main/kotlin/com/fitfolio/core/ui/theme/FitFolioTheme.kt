package com.fitfolio.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.fitfolio.core.database.storage.StoragePaths
import java.io.File

private val FitFolioLightColors = lightColorScheme(
    primary = Color(0xFF1F2937),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5E7EB),
    onPrimaryContainer = Color(0xFF111827),
    secondary = Color(0xFF4B5563),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE9E9E4),
    onSecondaryContainer = Color(0xFF1F2937),
    tertiary = Color(0xFF334E68),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD9E6F2),
    onTertiaryContainer = Color(0xFF102A43),
    background = Color(0xFFF7F7F5),
    onBackground = Color(0xFF141414),
    surface = Color(0xFFF7F7F5),
    onSurface = Color(0xFF141414),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F2EE),
    surfaceContainer = Color(0xFFECECE8),
    surfaceContainerHigh = Color(0xFFE5E5E0),
    surfaceVariant = Color(0xFFECECE8),
    onSurfaceVariant = Color(0xFF444440),
    outline = Color(0xFFC8C8C2),
    outlineVariant = Color(0xFFDCDCD6),
)

private val FitFolioDarkColors = darkColorScheme(
    primary = Color(0xFFE5E7EB),
    onPrimary = Color(0xFF111827),
    primaryContainer = Color(0xFF374151),
    onPrimaryContainer = Color(0xFFF9FAFB),
    secondary = Color(0xFF9CA3AF),
    onSecondary = Color(0xFF111827),
    secondaryContainer = Color(0xFF2B2B28),
    onSecondaryContainer = Color(0xFFE5E5E0),
    tertiary = Color(0xFF9FB3C8),
    onTertiary = Color(0xFF102A43),
    tertiaryContainer = Color(0xFF243B53),
    onTertiaryContainer = Color(0xFFD9E6F2),
    background = Color(0xFF141414),
    onBackground = Color(0xFFF5F5F3),
    surface = Color(0xFF141414),
    onSurface = Color(0xFFF5F5F3),
    surfaceContainerLowest = Color(0xFF0E0E0E),
    surfaceContainerLow = Color(0xFF1B1B19),
    surfaceContainer = Color(0xFF222220),
    surfaceContainerHigh = Color(0xFF2C2C29),
    surfaceVariant = Color(0xFF222220),
    onSurfaceVariant = Color(0xFFC8C8C2),
    outline = Color(0xFF52524D),
    outlineVariant = Color(0xFF343430),
)

/**
 * Semantic wardrobe tokens designed around neutral `#F7F7F5` / `#141414` cutout stages
 * so garment colors remain perceptually true without tinted background bleed.
 */
@Immutable
data class FitFolioSemanticColors(
    val cutoutStage: Color,
    val cutoutBorder: Color,
    val scorePositiveContainer: Color,
    val scorePositiveContent: Color,
    val untriedBadgeContainer: Color,
    val untriedBadgeContent: Color,
    val laundryContainer: Color,
    val laundryContent: Color,
)

private val LightSemanticColors = FitFolioSemanticColors(
    cutoutStage = Color(0xFFFFFFFF),
    cutoutBorder = Color(0xFFE0E0DA),
    scorePositiveContainer = Color(0xFFDCFCE7),
    scorePositiveContent = Color(0xFF166534),
    untriedBadgeContainer = Color(0xFFDBEAFE),
    untriedBadgeContent = Color(0xFF1E40AF),
    laundryContainer = Color(0xFFFEF3C7),
    laundryContent = Color(0xFF92400E),
)

private val DarkSemanticColors = FitFolioSemanticColors(
    cutoutStage = Color(0xFF1C1C1A),
    cutoutBorder = Color(0xFF343430),
    scorePositiveContainer = Color(0xFF14532D),
    scorePositiveContent = Color(0xFFBBF7D0),
    untriedBadgeContainer = Color(0xFF1E3A8A),
    untriedBadgeContent = Color(0xFFDBEAFE),
    laundryContainer = Color(0xFF78350F),
    laundryContent = Color(0xFFFEF3C7),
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
 * Shared neutral Material 3 Expressive theme for FitFolio (`#F7F7F5` light / `#141414` dark).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FitFolioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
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
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
