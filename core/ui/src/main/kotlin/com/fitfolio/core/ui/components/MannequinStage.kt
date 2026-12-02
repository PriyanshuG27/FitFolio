package com.fitfolio.core.ui.components

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val STAGE_ASPECT_RATIO = 2f / 3f
private const val LAYER_OVERLAY_SHIFT_DP = 6
private const val LAYER_OVERLAY_ALPHA = 0.88f

private const val MANNEQUIN_LIGHT_BASE_HEX = 0xFFE6DDD0
private const val MANNEQUIN_DARK_BASE_HEX = 0xFF2E2822

private const val MANNEQUIN_SHEEN_AGSL = """
uniform float2 uResolution;
uniform float4 uBaseColor;
uniform float4 uSheenColor;
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float dx = (uv.x - 0.42) * 1.45;
    float dy = (uv.y - 0.28) * 0.90;
    float dist = clamp(sqrt(dx * dx + dy * dy), 0.0, 1.0);
    float sheen = smoothstep(0.95, 0.05, dist) * 0.26;
    return half4(mix(uBaseColor.rgb, uSheenColor.rgb, sheen), uBaseColor.a);
}
"""

/**
 * Computes the normalized `[0f..1f]` horizontal alpha center-of-mass across [alphas]
 * for pixels whose alpha exceeds [alphaThreshold]. Defaults to `0.5f` when no opaque pixels exist
 * or dimensions are invalid.
 */
fun computeOpaqueCenterX(
    alphas: IntArray,
    width: Int,
    height: Int,
    alphaThreshold: Int = 20,
): Float = computeOpaqueCenterXInternal(
    pixelCount = alphas.size,
    width = width,
    height = height,
    alphaThreshold = alphaThreshold,
) { index -> alphas[index] }

/**
 * Computes the normalized `[0f..1f]` horizontal alpha center-of-mass directly from packed ARGB
 * pixels without allocating an intermediate alpha array.
 */
fun computeOpaqueCenterXFromArgb(
    argbPixels: IntArray,
    width: Int,
    height: Int,
    alphaThreshold: Int = 20,
): Float = computeOpaqueCenterXInternal(
    pixelCount = argbPixels.size,
    width = width,
    height = height,
    alphaThreshold = alphaThreshold,
) { index -> (argbPixels[index] ushr 24) and 0xFF }

private inline fun computeOpaqueCenterXInternal(
    pixelCount: Int,
    width: Int,
    height: Int,
    alphaThreshold: Int,
    alphaAt: (Int) -> Int,
): Float {
    if (width <= 0 || height <= 0 || pixelCount <= 0) return 0.5f
    val expected = width.toLong() * height.toLong()
    val limit = minOf(pixelCount.toLong(), expected).toInt()
    var weightedXSum = 0.0
    var alphaSum = 0L
    var opaqueCount = 0
    var x = 0
    for (i in 0 until limit) {
        val alpha = alphaAt(i)
        if (alpha > alphaThreshold && alpha > 0) {
            weightedXSum += (x + 0.5) * alpha.toDouble()
            alphaSum += alpha.toLong()
            opaqueCount++
        }
        x++
        if (x == width) x = 0
    }
    if (opaqueCount == 0 || alphaSum <= 0L) return 0.5f
    return (weightedXSum / (alphaSum.toDouble() * width.toDouble())).toFloat().coerceIn(0f, 1f)
}

/**
 * Derives an optional subtle mannequin tint from persisted [UserColorProfile] modifiers.
 */
fun deriveMannequinSkinToneTint(colorProfiles: List<UserColorProfile>): Color? {
    if (colorProfiles.isEmpty()) return null
    val byBucket = colorProfiles.associate { it.colorBucket to it.faceModifier }
    val warmSignal = (byBucket[ColorBucket.RUST_TERRACOTTA] ?: 0.0) +
        (byBucket[ColorBucket.BROWN_TAN] ?: 0.0) +
        (byBucket[ColorBucket.OFF_WHITE_CREAM] ?: 0.0)
    val coolSignal = (byBucket[ColorBucket.PASTEL_BLUE] ?: 0.0) +
        (byBucket[ColorBucket.WHITE] ?: 0.0) +
        (byBucket[ColorBucket.NAVY] ?: 0.0)
    val deepSignal = (byBucket[ColorBucket.BRIGHT_YELLOW_MUSTARD] ?: 0.0) +
        (byBucket[ColorBucket.BRIGHT_RED_ORANGE] ?: 0.0)

    return when {
        deepSignal > 0.25 && warmSignal >= coolSignal -> Color(0xFFA77E63)
        deepSignal > 0.25 -> Color(0xFF9E7B6C)
        warmSignal - coolSignal > 0.25 -> Color(0xFFDDC5AD)
        coolSignal - warmSignal > 0.25 -> Color(0xFFDCD3CC)
        else -> Color(0xFFE0D2C2)
    }
}

/**
 * Derives an optional subtle mannequin tint from an ephemeral [FaceUndertoneProfile].
 */
fun deriveMannequinSkinToneTint(profile: FaceUndertoneProfile?): Color? {
    if (profile == null) return null
    return when (profile.skinDepth) {
        SkinDepth.LIGHT -> when (profile.undertone) {
            Undertone.WARM -> Color(0xFFE8D3BE)
            Undertone.COOL -> Color(0xFFE5D7D0)
            Undertone.NEUTRAL -> Color(0xFFE6D8CA)
        }
        SkinDepth.MEDIUM -> when (profile.undertone) {
            Undertone.WARM -> Color(0xFFD1B193)
            Undertone.COOL -> Color(0xFFCAB1A4)
            Undertone.NEUTRAL -> Color(0xFFCDB29B)
        }
        SkinDepth.DEEP -> when (profile.undertone) {
            Undertone.WARM -> Color(0xFF9F775A)
            Undertone.COOL -> Color(0xFF967267)
            Undertone.NEUTRAL -> Color(0xFF9A7560)
        }
    }
}

private data class MannequinSlotAnchor(
    val yTop: Float,
    val yBottom: Float,
    val widthFraction: Float,
    val zIndex: Float,
)

private fun slotAnchorFor(slot: GarmentSlot, fit: GarmentFit? = null): MannequinSlotAnchor = when (slot) {
    GarmentSlot.FOOTWEAR -> MannequinSlotAnchor(yTop = 0.83f, yBottom = 0.96f, widthFraction = 0.34f, zIndex = 1f)
    GarmentSlot.BOTTOM -> MannequinSlotAnchor(yTop = 0.42f, yBottom = 0.87f, widthFraction = 0.44f, zIndex = 2f)
    GarmentSlot.TOP -> MannequinSlotAnchor(
        yTop = 0.17f,
        yBottom = 0.50f,
        widthFraction = if (fit == GarmentFit.RELAXED_OVERSIZED) 0.56f else 0.50f,
        zIndex = 3f,
    )
    GarmentSlot.LAYER -> MannequinSlotAnchor(yTop = 0.16f, yBottom = 0.54f, widthFraction = 0.58f, zIndex = 4f)
}

/**
 * Minimalist 2:3 tailor/atelier mannequin form silhouette (`#E6DDD0` light / `#2E2822` dark)
 * with subtle head, neck, shoulder (`0.18H`), waist (`0.43H`), hip (`0.50H`), and ankle (`0.88H`)
 * proportion guides, optional [skinToneTint], and API 33+ AGSL studio sheen.
 */
@Composable
fun MannequinSilhouetteCanvas(
    modifier: Modifier = Modifier,
    skinToneTint: Color? = null,
    showProportionGuides: Boolean = true,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val defaultBase = Color(if (isDark) MANNEQUIN_DARK_BASE_HEX else MANNEQUIN_LIGHT_BASE_HEX)
    val baseColor = remember(defaultBase, skinToneTint, isDark) {
        if (skinToneTint == null) {
            defaultBase
        } else {
            lerp(defaultBase, skinToneTint, if (isDark) 0.24f else 0.34f)
        }
    }
    val sheenColor = remember(baseColor, isDark) {
        if (isDark) {
            lerp(baseColor, Color(0xFF5A4E43), 0.55f)
        } else {
            lerp(baseColor, Color(0xFFFAF5EE), 0.65f)
        }
    }
    val outlineColor = remember(baseColor, isDark) {
        if (isDark) {
            lerp(baseColor, Color(0xFF6B5D50), 0.35f)
        } else {
            lerp(baseColor, Color(0xFFB3A28E), 0.38f)
        }
    }
    val guideColor = remember(outlineColor, isDark) {
        outlineColor.copy(alpha = if (isDark) 0.45f else 0.50f)
    }
    val agslBrush = remember(baseColor, sheenColor) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            createAgslMannequinSheenBrush(baseColor, sheenColor)
        } else {
            null
        }
    }

    Canvas(modifier = modifier.aspectRatio(STAGE_ASPECT_RATIO)) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f

        val fillBrush = agslBrush ?: Brush.verticalGradient(
            colors = listOf(sheenColor, baseColor, lerp(baseColor, outlineColor, 0.14f)),
        )

        // Subtle head oval (0.03H .. 0.114H)
        val headRect = Rect(
            left = cx - (w * 0.056f),
            top = h * 0.030f,
            right = cx + (w * 0.056f),
            bottom = h * 0.114f,
        )
        val headPath = Path().apply { addOval(headRect) }
        drawPath(path = headPath, brush = fillBrush)
        drawPath(path = headPath, color = outlineColor, style = Stroke(width = 1.dp.toPx()))

        // Continuous tailor silhouette (neck -> shoulder 0.18H -> waist 0.43H -> hip 0.50H -> ankle 0.88H -> base 0.96H)
        // Stays well inside 0.48W (max half-width 0.17W -> 0.34W total) and 0.03H..0.96H vertically.
        val bodyPath = Path().apply {
            moveTo(cx - w * 0.030f, h * 0.110f)
            lineTo(cx + w * 0.030f, h * 0.110f)
            lineTo(cx + w * 0.036f, h * 0.156f)

            // Right shoulder & torso
            cubicTo(
                cx + w * 0.092f, h * 0.160f,
                cx + w * 0.156f, h * 0.172f,
                cx + w * 0.165f, h * 0.192f,
            )
            cubicTo(
                cx + w * 0.168f, h * 0.252f,
                cx + w * 0.122f, h * 0.355f,
                cx + w * 0.098f, h * 0.430f,
            )
            // Right waist -> hip -> outer thigh -> ankle 0.88H -> foot 0.96H
            cubicTo(
                cx + w * 0.122f, h * 0.468f,
                cx + w * 0.136f, h * 0.495f,
                cx + w * 0.130f, h * 0.545f,
            )
            cubicTo(
                cx + w * 0.116f, h * 0.655f,
                cx + w * 0.094f, h * 0.775f,
                cx + w * 0.074f, h * 0.880f,
            )
            lineTo(cx + w * 0.086f, h * 0.942f)
            quadraticTo(cx + w * 0.086f, h * 0.960f, cx + w * 0.056f, h * 0.960f)
            lineTo(cx + w * 0.032f, h * 0.960f)
            quadraticTo(cx + w * 0.022f, h * 0.960f, cx + w * 0.022f, h * 0.880f)
            lineTo(cx + w * 0.016f, h * 0.705f)
            lineTo(cx + w * 0.008f, h * 0.550f)

            // Crotch apex
            quadraticTo(cx, h * 0.544f, cx - w * 0.008f, h * 0.550f)

            // Left inner leg -> foot -> outer ankle -> hip -> waist -> shoulder -> neck
            lineTo(cx - w * 0.016f, h * 0.705f)
            lineTo(cx - w * 0.022f, h * 0.880f)
            quadraticTo(cx - w * 0.022f, h * 0.960f, cx - w * 0.032f, h * 0.960f)
            lineTo(cx - w * 0.056f, h * 0.960f)
            quadraticTo(cx - w * 0.086f, h * 0.960f, cx - w * 0.086f, h * 0.942f)
            lineTo(cx - w * 0.074f, h * 0.880f)
            cubicTo(
                cx - w * 0.094f, h * 0.775f,
                cx - w * 0.116f, h * 0.655f,
                cx - w * 0.130f, h * 0.545f,
            )
            cubicTo(
                cx - w * 0.136f, h * 0.495f,
                cx - w * 0.122f, h * 0.468f,
                cx - w * 0.098f, h * 0.430f,
            )
            cubicTo(
                cx - w * 0.122f, h * 0.355f,
                cx - w * 0.168f, h * 0.252f,
                cx - w * 0.165f, h * 0.192f,
            )
            cubicTo(
                cx - w * 0.156f, h * 0.172f,
                cx - w * 0.092f, h * 0.160f,
                cx - w * 0.036f, h * 0.156f,
            )
            close()
        }

        drawPath(path = bodyPath, brush = fillBrush)
        drawPath(path = bodyPath, color = outlineColor, style = Stroke(width = 1.dp.toPx()))

        if (showProportionGuides) {
            drawAtelierProportionGuides(cx = cx, stageW = w, stageH = h, guideColor = guideColor)
        }
    }
}

private fun DrawScope.drawAtelierProportionGuides(
    cx: Float,
    stageW: Float,
    stageH: Float,
    guideColor: Color,
) {
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
    val strokeW = 0.8.dp.toPx()

    // Subtle vertical spine seam
    drawLine(
        color = guideColor.copy(alpha = guideColor.alpha * 0.65f),
        start = Offset(cx, stageH * 0.145f),
        end = Offset(cx, stageH * 0.535f),
        strokeWidth = strokeW,
        pathEffect = dashEffect,
    )

    // Anatomical landmark guides: shoulder 0.18H, waist 0.43H, hip 0.50H, ankle 0.88H
    val landmarks = listOf(
        0.18f to 0.38f,
        0.43f to 0.24f,
        0.50f to 0.30f,
        0.88f to 0.20f,
    )
    for ((yFrac, spanFrac) in landmarks) {
        val y = stageH * yFrac
        val halfSpan = stageW * spanFrac * 0.5f
        drawLine(
            color = guideColor,
            start = Offset(cx - halfSpan, y),
            end = Offset(cx + halfSpan, y),
            strokeWidth = strokeW,
            pathEffect = dashEffect,
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createAgslMannequinSheenBrush(
    baseColor: Color,
    sheenColor: Color,
): Brush? = runCatching {
    val shader = RuntimeShader(MANNEQUIN_SHEEN_AGSL)
    // Probe uniform binding up front so headless test runners without AGSL fall back safely.
    shader.setFloatUniform("uResolution", 100f, 150f)
    shader.setFloatUniform("uBaseColor", baseColor.red, baseColor.green, baseColor.blue, baseColor.alpha)
    shader.setFloatUniform("uSheenColor", sheenColor.red, sheenColor.green, sheenColor.blue, sheenColor.alpha)
    object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            shader.setFloatUniform("uResolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            shader.setFloatUniform("uBaseColor", baseColor.red, baseColor.green, baseColor.blue, baseColor.alpha)
            shader.setFloatUniform("uSheenColor", sheenColor.red, sheenColor.green, sheenColor.blue, sheenColor.alpha)
            return shader
        }
    }
}.getOrNull()

/**
 * Static 2:3 read-only layered mannequin view rendering [outfit] cutouts in anatomical z-order
 * (`Mannequin Base z=0 < Footwear z=1 < Bottom z=2 < Top z=3 < Layer z=4`).
 */
@Composable
fun MannequinStage(
    outfit: OutfitCandidate,
    modifier: Modifier = Modifier,
    onGarmentClick: ((Garment) -> Unit)? = null,
    openLayerOverlay: Boolean = false,
    skinToneTint: Color? = null,
) {
    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(STAGE_ASPECT_RATIO)
            .clipToBounds(),
    ) {
        val density = LocalDensity.current
        val stageW = if (maxWidth != Dp.Infinity) maxWidth else 220.dp
        val stageH = if (maxHeight != Dp.Infinity) maxHeight else 330.dp
        val stageWPx = with(density) { stageW.toPx() }
        val stageHPx = with(density) { stageH.toPx() }

        // z = 0: Mannequin Base (0.03H..0.96H, 0.48W)
        MannequinSilhouetteCanvas(
            skinToneTint = skinToneTint,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f),
        )

        // z = 1: FOOTWEAR
        MannequinGarmentLayer(
            garment = outfit.footwear,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = false,
            exposeContentDescription = true,
            onClick = onGarmentClick?.let { cb -> { cb(outfit.footwear) } },
        )

        // z = 2: BOTTOM
        MannequinGarmentLayer(
            garment = outfit.bottom,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = false,
            exposeContentDescription = true,
            onClick = onGarmentClick?.let { cb -> { cb(outfit.bottom) } },
        )

        // z = 3: TOP
        MannequinGarmentLayer(
            garment = outfit.top,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = false,
            exposeContentDescription = true,
            onClick = onGarmentClick?.let { cb -> { cb(outfit.top) } },
        )

        // z = 4: LAYER (optional)
        outfit.layer?.let { layer ->
            MannequinGarmentLayer(
                garment = layer,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = openLayerOverlay,
                exposeContentDescription = true,
                onClick = onGarmentClick?.let { cb -> { cb(layer) } },
            )
        }
    }
}

/**
 * Interactive 2:3 Mix-and-Match mannequin stage combining unclipped anatomical z-ordered cutouts
 * synced to the 4 [PagerState]s with 4 stacked, non-overlapping [HorizontalPager] swipe bands.
 */
@Composable
fun MannequinStudioStage(
    layerItems: List<Garment?>,
    layerPagerState: PagerState,
    layerLocked: Boolean,
    onToggleLayerLock: () -> Unit,
    topItems: List<Garment>,
    topPagerState: PagerState,
    topLocked: Boolean,
    onToggleTopLock: () -> Unit,
    bottomItems: List<Garment>,
    bottomPagerState: PagerState,
    bottomLocked: Boolean,
    onToggleBottomLock: () -> Unit,
    footwearItems: List<Garment>,
    footwearPagerState: PagerState,
    footwearLocked: Boolean,
    onToggleFootwearLock: () -> Unit,
    modifier: Modifier = Modifier,
    openLayerOverlay: Boolean = false,
    skinToneTint: Color? = null,
    nowEpochMs: Long = System.currentTimeMillis(),
    onGarmentTap: ((Garment) -> Unit)? = null,
) {
    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(STAGE_ASPECT_RATIO)
            .clipToBounds(),
    ) {
        val density = LocalDensity.current
        val stageW = if (maxWidth != Dp.Infinity) maxWidth else 260.dp
        val stageH = if (maxHeight != Dp.Infinity) maxHeight else 390.dp
        val stageWPx = with(density) { stageW.toPx() }
        val stageHPx = with(density) { stageH.toPx() }

        // Layer A: Unclipped z-ordered mannequin + cutouts synced to the 4 PagerStates
        MannequinSilhouetteCanvas(
            skinToneTint = skinToneTint,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f),
        )

        StudioSyncedCutoutsForSlot(
            items = footwearItems,
            pagerState = footwearPagerState,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = false,
        )
        StudioSyncedCutoutsForSlot(
            items = bottomItems,
            pagerState = bottomPagerState,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = false,
        )
        StudioSyncedCutoutsForSlot(
            items = topItems,
            pagerState = topPagerState,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = false,
        )
        StudioSyncedCutoutsForSlot(
            items = layerItems,
            pagerState = layerPagerState,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = openLayerOverlay,
        )

        // Layer B: 4 stacked, non-overlapping interactive HorizontalPager bands
        Column(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(10f),
        ) {
            StudioPagerBand(
                slot = GarmentSlot.LAYER,
                items = layerItems,
                pagerState = layerPagerState,
                locked = layerLocked,
                onToggleLock = onToggleLayerLock,
                nowEpochMs = nowEpochMs,
                onGarmentTap = onGarmentTap,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.22f),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            StudioPagerBand(
                slot = GarmentSlot.TOP,
                items = topItems,
                pagerState = topPagerState,
                locked = topLocked,
                onToggleLock = onToggleTopLock,
                nowEpochMs = nowEpochMs,
                onGarmentTap = onGarmentTap,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.26f),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            StudioPagerBand(
                slot = GarmentSlot.BOTTOM,
                items = bottomItems,
                pagerState = bottomPagerState,
                locked = bottomLocked,
                onToggleLock = onToggleBottomLock,
                nowEpochMs = nowEpochMs,
                onGarmentTap = onGarmentTap,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.32f),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            StudioPagerBand(
                slot = GarmentSlot.FOOTWEAR,
                items = footwearItems,
                pagerState = footwearPagerState,
                locked = footwearLocked,
                onToggleLock = onToggleFootwearLock,
                nowEpochMs = nowEpochMs,
                onGarmentTap = onGarmentTap,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.20f),
            )
        }
    }
}

@Composable
private fun StudioSyncedCutoutsForSlot(
    items: List<Garment?>,
    pagerState: PagerState,
    stageW: Dp,
    stageH: Dp,
    stageWPx: Float,
    stageHPx: Float,
    openLayerOverlay: Boolean,
) {
    if (items.isEmpty()) return
    val currentPage = pagerState.currentPage.coerceIn(0, items.lastIndex)
    val fraction = pagerState.currentPageOffsetFraction

    items[currentPage]?.let { current ->
        MannequinGarmentLayer(
            garment = current,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = openLayerOverlay,
            dragTranslationXPx = -fraction * stageWPx,
            dragAlpha = (1f - abs(fraction) * 0.35f).coerceIn(0.45f, 1f),
            exposeContentDescription = false,
            onClick = null,
        )
    }

    if (fraction > 0.001f && currentPage + 1 <= items.lastIndex) {
        items[currentPage + 1]?.let { next ->
            MannequinGarmentLayer(
                garment = next,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = openLayerOverlay,
                dragTranslationXPx = (1f - fraction) * stageWPx,
                dragAlpha = (0.65f + abs(fraction) * 0.35f).coerceIn(0.45f, 1f),
                exposeContentDescription = false,
                onClick = null,
            )
        }
    } else if (fraction < -0.001f && currentPage - 1 >= 0) {
        items[currentPage - 1]?.let { prev ->
            MannequinGarmentLayer(
                garment = prev,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = openLayerOverlay,
                dragTranslationXPx = (-1f - fraction) * stageWPx,
                dragAlpha = (0.65f + abs(fraction) * 0.35f).coerceIn(0.45f, 1f),
                exposeContentDescription = false,
                onClick = null,
            )
        }
    }
}

@Composable
private fun MannequinGarmentLayer(
    garment: Garment,
    stageW: Dp,
    stageH: Dp,
    stageWPx: Float,
    stageHPx: Float,
    openLayerOverlay: Boolean,
    dragTranslationXPx: Float = 0f,
    dragAlpha: Float = 1f,
    exposeContentDescription: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val anchor = slotAnchorFor(garment.slot, garment.fit)
    val slotWidth = stageW * anchor.widthFraction
    val slotHeight = stageH * (anchor.yBottom - anchor.yTop)
    val xStart = (stageW - slotWidth) * 0.5f
    val yTop = stageH * anchor.yTop

    val layerShiftDp by animateDpAsState(
        targetValue = if (garment.slot == GarmentSlot.LAYER && openLayerOverlay) LAYER_OVERLAY_SHIFT_DP.dp else 0.dp,
        animationSpec = tween(durationMillis = 180),
        label = "layerOverlayShift",
    )
    val layerAlpha by animateFloatAsState(
        targetValue = if (garment.slot == GarmentSlot.LAYER && openLayerOverlay) LAYER_OVERLAY_ALPHA else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "layerOverlayAlpha",
    )
    val density = LocalDensity.current
    val layerShiftPx = with(density) { layerShiftDp.toPx() }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Box(
        modifier = Modifier
            .zIndex(anchor.zIndex)
            .offset(x = xStart, y = yTop)
            .size(width = slotWidth, height = slotHeight)
            .graphicsLayer {
                translationX = (garment.mannequinOffset.offsetX * stageWPx) + layerShiftPx + dragTranslationXPx
                translationY = garment.mannequinOffset.offsetY * stageHPx
                scaleX = garment.mannequinOffset.scale
                scaleY = garment.mannequinOffset.scale
                alpha = (layerAlpha * dragAlpha).coerceIn(0f, 1f)
            }
            .then(
                when (garment.slot) {
                    GarmentSlot.FOOTWEAR -> Modifier.drawBehind {
                        val shadowColor = Color.Black.copy(alpha = if (isDark) 0.28f else 0.14f)
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(shadowColor, Color.Transparent),
                                center = Offset(size.width * 0.5f, size.height * 0.94f),
                                radius = (size.width * 0.45f).coerceAtLeast(1f),
                            ),
                            topLeft = Offset(size.width * 0.08f, size.height * 0.84f),
                            size = Size(size.width * 0.84f, size.height * 0.16f),
                        )
                    }
                    GarmentSlot.LAYER -> Modifier.drawBehind {
                        val elevationShadow = Color.Black.copy(alpha = if (isDark) 0.24f else 0.10f)
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(elevationShadow, Color.Transparent),
                                center = Offset(size.width * 0.5f, size.height * 0.54f),
                                radius = (size.maxDimension * 0.48f).coerceAtLeast(1f),
                            ),
                            topLeft = Offset(size.width * 0.08f, size.height * 0.12f),
                            size = Size(size.width * 0.84f, size.height * 0.84f),
                        )
                    }
                    else -> Modifier
                },
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = garment.name,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = if (garment.slot == GarmentSlot.FOOTWEAR) Alignment.BottomCenter else Alignment.TopCenter,
    ) {
        CutoutImage(
            imageCutoutPath = garment.imageCutoutPath,
            contentDescription = if (exposeContentDescription) garment.name else null,
            slotFallback = garment.slot,
            cornerRadius = 10.dp,
            contentScale = ContentScale.Fit,
            showFrame = false,
            alignment = if (garment.slot == GarmentSlot.FOOTWEAR) Alignment.BottomCenter else Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun StudioPagerBand(
    slot: GarmentSlot,
    items: List<Garment?>,
    pagerState: PagerState,
    locked: Boolean,
    onToggleLock: () -> Unit,
    nowEpochMs: Long,
    onGarmentTap: ((Garment) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val scope = rememberCoroutineScope()
    val safeIndex = if (items.isNotEmpty()) pagerState.currentPage.coerceIn(0, items.lastIndex) else -1
    val currentItem = if (safeIndex >= 0) items[safeIndex] else null
    val isCooldown = currentItem?.isOnCooldown(nowEpochMs) == true
    val canStepPrev = !locked && safeIndex > 0
    val canStepNext = !locked && safeIndex >= 0 && safeIndex < items.lastIndex

    Box(modifier = modifier) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !locked,
            beyondViewportPageCount = 0,
            modifier = Modifier
                .fillMaxSize()
                .testTag("studio_pager_${slot.name}"),
        ) { page ->
            val pageItem = items.getOrNull(page)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (pageItem != null) {
                            Modifier
                                .semantics { contentDescription = pageItem.name }
                                .clickable(
                                    enabled = onGarmentTap != null,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onGarmentTap?.invoke(pageItem) },
                                )
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (slot == GarmentSlot.LAYER && pageItem == null) {
                    Surface(
                        shape = CircleShape,
                        color = semantic.studioCard.copy(alpha = 0.90f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = "No Layer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        // Left edge controls: Lock toggle + Previous (<) step button
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioControlPillButton(
                onClick = onToggleLock,
                enabled = true,
                highlighted = locked,
                contentDescription = if (locked) "Unlock ${slot.displayName()}" else "Lock ${slot.displayName()}",
                modifier = Modifier.testTag("studio_lock_${slot.name}"),
            ) { tint ->
                Icon(
                    painter = painterResource(
                        if (locked) R.drawable.ic_fitfolio_lock else R.drawable.ic_fitfolio_lock_open,
                    ),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(15.dp),
                )
            }
            StudioControlPillButton(
                onClick = {
                    if (canStepPrev) {
                        scope.launch {
                            pagerState.animateScrollToPage((safeIndex - 1).coerceAtLeast(0))
                        }
                    }
                },
                enabled = canStepPrev,
                highlighted = false,
                contentDescription = "Previous ${slot.displayName()}",
            ) { tint ->
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // Right edge controls: Optional Laundry badge + Next (>) step button
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isCooldown) {
                Surface(
                    shape = CircleShape,
                    color = semantic.laundryContainer.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, semantic.laundryContent.copy(alpha = 0.25f)),
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        contentDescription = "${slot.displayName()} in laundry cooldown"
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fitfolio_laundry),
                            contentDescription = null,
                            tint = semantic.laundryContent,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "Laundry",
                            style = MaterialTheme.typography.labelSmall,
                            color = semantic.laundryContent,
                            maxLines = 1,
                        )
                    }
                }
            }
            StudioControlPillButton(
                onClick = {
                    if (canStepNext) {
                        scope.launch {
                            pagerState.animateScrollToPage((safeIndex + 1).coerceAtMost(items.lastIndex))
                        }
                    }
                },
                enabled = canStepNext,
                highlighted = false,
                contentDescription = "Next ${slot.displayName()}",
            ) { tint ->
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun StudioControlPillButton(
    onClick: () -> Unit,
    enabled: Boolean,
    highlighted: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val containerColor = when {
        highlighted -> MaterialTheme.colorScheme.primary
        enabled -> semantic.studioCard.copy(alpha = 0.88f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f)
    }
    val contentTint = when {
        highlighted -> MaterialTheme.colorScheme.onPrimary
        enabled -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    val borderColor = when {
        highlighted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .pressableScale(enabled = enabled, pressedScale = 0.90f)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            icon(contentTint)
        }
    }
}
