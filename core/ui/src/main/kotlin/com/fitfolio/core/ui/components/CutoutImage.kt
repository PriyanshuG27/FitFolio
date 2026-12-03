package com.fitfolio.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
 * Warm neutral-studio garment cutout pedestal that validates paths strictly inside
 * `filesDir/cutouts/` before delegating to Coil 3.
 */
@Composable
fun CutoutImage(
    imageCutoutPath: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    slotFallback: GarmentSlot = GarmentSlot.TOP,
    cornerRadius: Dp = 18.dp,
    contentScale: ContentScale = ContentScale.Fit,
    showFrame: Boolean = true,
    alignment: Alignment = Alignment.Center,
    innerPadding: Dp = if (showFrame) 8.dp else 4.dp,
) {
    val context = LocalContext.current
    val cutoutsDir = rememberCutoutsDirCompat()
    val safeFile = remember(cutoutsDir, imageCutoutPath) {
        resolveSafeCutoutFile(cutoutsDir, imageCutoutPath)
    }
    val shape = RoundedCornerShape(cornerRadius)
    val semantic = FitFolioThemeTokens.semantic
    val studioGradient = remember(semantic.studioCard, semantic.cutoutStage) {
        Brush.verticalGradient(
            colors = listOf(
                semantic.studioCard.copy(alpha = 0.72f),
                semantic.cutoutStage,
            ),
        )
    }

    val containerModifier = if (showFrame) {
        modifier
            .clip(shape)
            .background(studioGradient)
            .border(1.dp, semantic.cutoutBorder, shape)
    } else {
        modifier.clip(shape)
    }

    Box(
        modifier = containerModifier,
        contentAlignment = alignment,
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
                alignment = alignment,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            val fallbackIcon = when (slotFallback) {
                GarmentSlot.LAYER -> R.drawable.ic_fitfolio_layers
                GarmentSlot.ONE_PIECE -> R.drawable.ic_fitfolio_one_piece
                GarmentSlot.ACCESSORY -> R.drawable.ic_fitfolio_accessory
                GarmentSlot.TOP,
                GarmentSlot.BOTTOM,
                GarmentSlot.FOOTWEAR -> R.drawable.ic_fitfolio_garment
            }
            Icon(
                painter = painterResource(fallbackIcon),
                contentDescription = contentDescription,
                tint = semantic.bronzeAccent.copy(alpha = 0.65f),
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

@Composable
private fun rememberCutoutsDirCompat(): File =
    com.fitfolio.core.ui.theme.rememberCutoutsDir()
