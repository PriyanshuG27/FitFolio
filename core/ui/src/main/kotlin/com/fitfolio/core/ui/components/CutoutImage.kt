package com.fitfolio.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import java.io.File

/**
 * Resolves [imageCutoutPath] strictly within [cutoutsDir] via [CutoutPathValidator].
 * Returns null if blank, invalid, escaping private storage, or not present on disk.
 */
fun resolveSafeCutoutFile(cutoutsDir: File, imageCutoutPath: String): File? {
    if (imageCutoutPath.isBlank()) return null
    val resolved = try {
        CutoutPathValidator.resolveCutoutFile(cutoutsDir, imageCutoutPath)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    } ?: return null
    return resolved.takeIf { it.exists() && it.isFile }
}

/**
 * Neutral-stage garment cutout viewer that validates paths strictly inside `filesDir/cutouts/`
 * before delegating to Coil 3.
 */
@Composable
fun CutoutImage(
    imageCutoutPath: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    slotFallback: GarmentSlot = GarmentSlot.TOP,
    cornerRadius: Dp = 16.dp,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val context = LocalContext.current
    val cutoutsDir = rememberCutoutsDirCompat()
    val safeFile = remember(cutoutsDir, imageCutoutPath) {
        resolveSafeCutoutFile(cutoutsDir, imageCutoutPath)
    }
    val shape = RoundedCornerShape(cornerRadius)
    val semantic = FitFolioThemeTokens.semantic

    Box(
        modifier = modifier
            .clip(shape)
            .background(semantic.cutoutStage)
            .border(1.dp, semantic.cutoutBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (safeFile != null) {
            val request = remember(context, safeFile) {
                ImageRequest.Builder(context)
                    .data(safeFile)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
            )
        } else {
            val fallbackIcon = when (slotFallback) {
                GarmentSlot.LAYER -> R.drawable.ic_fitfolio_layers
                GarmentSlot.TOP,
                GarmentSlot.BOTTOM,
                GarmentSlot.FOOTWEAR -> R.drawable.ic_fitfolio_garment
            }
            Icon(
                painter = painterResource(fallbackIcon),
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun rememberCutoutsDirCompat(): File =
    com.fitfolio.core.ui.theme.rememberCutoutsDir()
