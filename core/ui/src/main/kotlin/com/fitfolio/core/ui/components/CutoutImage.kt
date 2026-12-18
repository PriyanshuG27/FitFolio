package com.fitfolio.core.ui.components

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.atelierSharedGarment
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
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
 * `filesDir/cutouts/` before delegating to Coil 3, with optional shared-element wiring
 * and subtle crossfade settle.
 */
@Composable
fun CutoutImage(
    imageCutoutPath: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    slotFallback: GarmentSlot = GarmentSlot.TOP,
    cornerRadius: Dp = 14.dp,
    contentScale: ContentScale = ContentScale.Fit,
    showFrame: Boolean = true,
    alignment: Alignment = Alignment.Center,
    innerPadding: Dp = if (showFrame) 8.dp else 4.dp,
    sharedKey: String? = null,
    castShadow: Boolean = false,
    autoTrim: Boolean = false,
    crossfadeDurationMs: Int = 180,
) {
    val context = LocalContext.current
    val cutoutsDir = rememberCutoutsDirCompat()
    val safeFile = remember(cutoutsDir, imageCutoutPath) {
        resolveSafeCutoutFile(cutoutsDir, imageCutoutPath)
    }
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val shape = RoundedCornerShape(cornerRadius)
    val semantic = FitFolioThemeTokens.semantic

    val sharedModifier = if (!sharedKey.isNullOrBlank()) {
        modifier.atelierSharedGarment(sharedKey = sharedKey)
    } else {
        modifier
    }

    val containerModifier = if (showFrame) {
        sharedModifier
            .clip(shape)
            .background(semantic.cutoutStage)
            .border(1.dp, semantic.cutoutBorder, shape)
    } else {
        sharedModifier.clip(shape)
    }

    BoxWithConstraints(
        modifier = containerModifier,
        contentAlignment = alignment,
    ) {
        if (safeFile != null) {
            val opaqueBounds = rememberCutoutOpaqueBounds(
                imageCutoutPath = imageCutoutPath,
                enabled = autoTrim,
            )
            var imageSettled by remember(safeFile, prefersReducedMotion) {
                mutableStateOf(prefersReducedMotion)
            }
            val settleScale by animateFloatAsState(
                targetValue = if (imageSettled) 1f else 0.975f,
                animationSpec = if (prefersReducedMotion) {
                    snap()
                } else {
                    tween(durationMillis = 220, easing = FitFolioMotion.EditorialEase)
                },
                label = "cutoutSettleScale",
            )
            val animatedTrimScale by animateFloatAsState(
                targetValue = if (autoTrim) opaqueBounds.trimScale else 1f,
                animationSpec = if (prefersReducedMotion) {
                    snap()
                } else {
                    tween(durationMillis = 240, easing = FitFolioMotion.EditorialEase)
                },
                label = "cutoutTrimScale",
            )
            val animatedTrimOffsetX by animateFloatAsState(
                targetValue = if (autoTrim) opaqueBounds.offsetXFraction else 0f,
                animationSpec = if (prefersReducedMotion) {
                    snap()
                } else {
                    tween(durationMillis = 240, easing = FitFolioMotion.EditorialEase)
                },
                label = "cutoutTrimOffsetX",
            )
            val animatedTrimOffsetY by animateFloatAsState(
                targetValue = if (autoTrim) opaqueBounds.offsetYFraction else 0f,
                animationSpec = if (prefersReducedMotion) {
                    snap()
                } else {
                    tween(durationMillis = 240, easing = FitFolioMotion.EditorialEase)
                },
                label = "cutoutTrimOffsetY",
            )
            val density = LocalDensity.current
            val trimShiftXPx = with(density) { (maxWidth - innerPadding * 2).coerceAtLeast(1.dp).toPx() } *
                animatedTrimOffsetX * animatedTrimScale
            val trimShiftYPx = with(density) { (maxHeight - innerPadding * 2).coerceAtLeast(1.dp).toPx() } *
                animatedTrimOffsetY * animatedTrimScale
            val resolvedCrossfadeMs = if (prefersReducedMotion) 0 else crossfadeDurationMs.coerceAtLeast(0)
            val request = remember(context, safeFile, resolvedCrossfadeMs) {
                ImageRequest.Builder(context)
                    .data(safeFile)
                    .crossfade(resolvedCrossfadeMs)
                    .build()
            }
            if (castShadow) {
                val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                val shadowAlpha = when {
                    isDark && supportsBlur -> 0.32f
                    isDark -> 0.24f
                    supportsBlur -> 0.20f
                    else -> 0.16f
                }
                val offsetXPx = with(density) { 1.5.dp.toPx() }
                val offsetYPx = with(density) { 4.dp.toPx() }
                val shadowBlurModifier = if (supportsBlur) {
                    Modifier.blur(
                        radius = 5.dp,
                        edgeTreatment = BlurredEdgeTreatment.Unbounded,
                    )
                } else {
                    Modifier
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = contentScale,
                    alignment = alignment,
                    colorFilter = ColorFilter.tint(Color(0xFF1B1815), BlendMode.SrcIn),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .graphicsLayer {
                            translationX = trimShiftXPx + offsetXPx
                            translationY = trimShiftYPx + offsetYPx
                            scaleX = settleScale * animatedTrimScale * 1.015f
                            scaleY = settleScale * animatedTrimScale * 1.015f
                            alpha = shadowAlpha
                        }
                        .then(shadowBlurModifier),
                )
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                alignment = alignment,
                onSuccess = { imageSettled = true },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .graphicsLayer {
                        translationX = trimShiftXPx
                        translationY = trimShiftYPx
                        scaleX = settleScale * animatedTrimScale
                        scaleY = settleScale * animatedTrimScale
                    },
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
