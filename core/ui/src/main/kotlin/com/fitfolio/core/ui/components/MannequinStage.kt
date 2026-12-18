package com.fitfolio.core.ui.components

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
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
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.atelierStageMorphElement
import com.fitfolio.core.ui.theme.atelierStageMorphKey
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberGyroParallaxOffset
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val STAGE_ASPECT_RATIO = 2f / 3f
private const val LAYER_OVERLAY_SHIFT_DP = 6
private const val LAYER_OVERLAY_ALPHA = 0.88f

internal const val MANNEQUIN_SHEEN_AGSL = """
uniform float2 uResolution;
uniform float4 uBaseColor;
uniform float4 uSheenColor;
uniform float2 uTiltOffset;
uniform float uDragHighlight;
uniform float2 uTouchPoint;
uniform float uTouchIntensity;
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float2 tilt = clamp(uTiltOffset, float2(-1.0), float2(1.0));
    float2 center = float2(0.50, 0.44) + tilt * float2(0.16, 0.10);
    float2 delta = (uv - center) * float2(1.85, 1.30);
    float dist = clamp(length(delta), 0.0, 1.0);
    float glow = smoothstep(0.92, 0.0, dist);
    float2 touchCenter = clamp(uTouchPoint, float2(0.0), float2(1.0));
    float2 touchDelta = (uv - touchCenter) * float2(1.50, 1.05);
    float touchGlow = smoothstep(0.45, 0.0, length(touchDelta)) * clamp(uTouchIntensity, 0.0, 1.0) * 0.22;
    float tiltStrength = clamp(length(tilt) * 0.06, 0.0, 0.06);
    float dragStrength = clamp(uDragHighlight, 0.0, 1.0) * 0.16;
    float sheenMix = glow * (uSheenColor.a + tiltStrength + dragStrength) + touchGlow;
    float grain = (fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453) - 0.5) * 0.02;
    half3 mixed = mix(half3(uBaseColor.rgb), half3(uSheenColor.rgb), half(clamp(sheenMix, 0.0, 0.45)));
    half3 finalRgb = clamp(mixed + half3(half(grain)), half3(0.0), half3(1.0));
    return half4(finalRgb * half(uBaseColor.a), half(uBaseColor.a));
}
"""

internal fun probeMannequinSheenShader(
    shaderSource: String = MANNEQUIN_SHEEN_AGSL,
    sdkInt: Int = Build.VERSION.SDK_INT,
): RuntimeShader? {
    if (sdkInt < Build.VERSION_CODES.TIRAMISU || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return null
    }
    return runCatching { createRuntimeShader(shaderSource) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createRuntimeShader(shaderSource: String): RuntimeShader =
    RuntimeShader(shaderSource)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun updateMannequinSheenUniforms(
    runtimeShader: RuntimeShader,
    size: Size,
    baseColor: Color,
    sheenColor: Color,
    tiltOffset: Offset,
    dragHighlight: Float,
    touchPoint: Offset = Offset(0.5f, 0.44f),
    touchIntensity: Float = 0f,
) {
    runtimeShader.setFloatUniform(
        "uResolution",
        size.width.coerceAtLeast(1f),
        size.height.coerceAtLeast(1f),
    )
    runtimeShader.setFloatUniform(
        "uBaseColor",
        baseColor.red,
        baseColor.green,
        baseColor.blue,
        baseColor.alpha,
    )
    runtimeShader.setFloatUniform(
        "uSheenColor",
        sheenColor.red,
        sheenColor.green,
        sheenColor.blue,
        sheenColor.alpha,
    )
    runtimeShader.setFloatUniform(
        "uTiltOffset",
        tiltOffset.x.coerceIn(-1f, 1f),
        tiltOffset.y.coerceIn(-1f, 1f),
    )
    runtimeShader.setFloatUniform(
        "uDragHighlight",
        dragHighlight.coerceIn(0f, 1f),
    )
    runtimeShader.setFloatUniform(
        "uTouchPoint",
        touchPoint.x.coerceIn(0f, 1f),
        touchPoint.y.coerceIn(0f, 1f),
    )
    runtimeShader.setFloatUniform(
        "uTouchIntensity",
        touchIntensity.coerceIn(0f, 1f),
    )
}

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

data class MannequinSlotAnchor(
    val yTop: Float,
    val yBottom: Float,
    val widthFraction: Float,
    val zIndex: Float,
    val xCenterFraction: Float = 0.5f,
)

@JvmOverloads
fun mannequinSlotAnchorFor(
    slot: GarmentSlot,
    fit: GarmentFit? = null,
    subCategory: String? = null,
): MannequinSlotAnchor = when (slot) {
    GarmentSlot.FOOTWEAR -> MannequinSlotAnchor(yTop = 0.848f, yBottom = 0.972f, widthFraction = 0.34f, zIndex = 1f)
    GarmentSlot.BOTTOM -> MannequinSlotAnchor(
        yTop = 0.415f,
        yBottom = 0.905f,
        widthFraction = if (fit == GarmentFit.RELAXED_OVERSIZED) 0.43f else 0.39f,
        zIndex = 2f,
    )
    GarmentSlot.TOP -> MannequinSlotAnchor(
        yTop = 0.175f,
        yBottom = 0.535f,
        widthFraction = if (fit == GarmentFit.RELAXED_OVERSIZED) 0.53f else 0.47f,
        zIndex = 3f,
    )
    GarmentSlot.ONE_PIECE -> MannequinSlotAnchor(
        yTop = 0.170f,
        yBottom = 0.850f,
        widthFraction = if (fit == GarmentFit.RELAXED_OVERSIZED) 0.52f else 0.46f,
        zIndex = 3f,
    )
    GarmentSlot.LAYER -> MannequinSlotAnchor(yTop = 0.165f, yBottom = 0.560f, widthFraction = 0.55f, zIndex = 4f)
    GarmentSlot.ACCESSORY -> accessoryAnchorFor(subCategory)
}

private fun accessoryAnchorFor(subCategory: String?): MannequinSlotAnchor {
    val normalized = subCategory?.trim()?.lowercase().orEmpty()
    return when {
        "watch" in normalized -> MannequinSlotAnchor(
            yTop = 0.460f,
            yBottom = 0.550f,
            widthFraction = 0.16f,
            zIndex = 5f,
            xCenterFraction = 0.76f,
        )
        "necklace" in normalized || "scarf" in normalized -> MannequinSlotAnchor(
            yTop = 0.135f,
            yBottom = 0.255f,
            widthFraction = 0.24f,
            zIndex = 5f,
            xCenterFraction = 0.50f,
        )
        "cap" in normalized || "hat" in normalized || "sunglass" in normalized -> MannequinSlotAnchor(
            yTop = 0.025f,
            yBottom = 0.135f,
            widthFraction = 0.24f,
            zIndex = 5f,
            xCenterFraction = 0.50f,
        )
        "belt" in normalized -> MannequinSlotAnchor(
            yTop = 0.400f,
            yBottom = 0.465f,
            widthFraction = 0.34f,
            zIndex = 5f,
            xCenterFraction = 0.50f,
        )
        else -> MannequinSlotAnchor(
            yTop = 0.430f,
            yBottom = 0.610f,
            widthFraction = 0.25f,
            zIndex = 5f,
            xCenterFraction = 0.75f,
        )
    }
}

/**
 * Editorial 2:3 boutique mannequin silhouette featuring matte obsidian resin in light theme
 * and matte alabaster plaster in dark theme, optional subtle [skinToneTint], optional
 * [fadeFootTipsForFootwear] when shoes cover bare feet, and an optional API 33+ AGSL
 * paper-grain & physical-interaction sheen backdrop ([showStudioBackdrop]).
 */
@Composable
fun MannequinSilhouetteCanvas(
    modifier: Modifier = Modifier,
    skinToneTint: Color? = null,
    fadeFootTipsForFootwear: Boolean = false,
    tiltOffset: Offset = Offset.Zero,
    dragHighlight: Float = 0f,
    touchPoint: Offset = Offset(0.5f, 0.44f),
    touchIntensity: Float = 0f,
    showStudioBackdrop: Boolean = false,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val semantic = FitFolioThemeTokens.semantic
    val backdropBase = semantic.cutoutStage
    val sheenColor = semantic.bronzeAccent.copy(alpha = if (isDark) 0.06f else 0.04f)
    val runtimeShader = remember(showStudioBackdrop) {
        if (showStudioBackdrop) probeMannequinSheenShader() else null
    }
    val shaderBrush = remember(runtimeShader) {
        if (runtimeShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { ShaderBrush(runtimeShader) }.getOrNull()
        } else {
            null
        }
    }
    val mannequinTintFilter = remember(skinToneTint, isDark) {
        if (skinToneTint == null) {
            null
        } else {
            val blend = if (isDark) 0.22f else 0.14f
            val keep = 1f - blend
            ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        keep, 0f, 0f, 0f, skinToneTint.red * 255f * blend,
                        0f, keep, 0f, 0f, skinToneTint.green * 255f * blend,
                        0f, 0f, keep, 0f, skinToneTint.blue * 255f * blend,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }
    }

    Box(modifier = modifier.aspectRatio(STAGE_ASPECT_RATIO)) {
        if (showStudioBackdrop) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (runtimeShader != null &&
                    shaderBrush != null &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ) {
                    val drawn = runCatching {
                        updateMannequinSheenUniforms(
                            runtimeShader = runtimeShader,
                            size = size,
                            baseColor = backdropBase,
                            sheenColor = sheenColor,
                            tiltOffset = tiltOffset,
                            dragHighlight = dragHighlight,
                            touchPoint = touchPoint,
                            touchIntensity = touchIntensity,
                        )
                        drawRect(brush = shaderBrush)
                    }.isSuccess
                    if (!drawn) {
                        drawRect(color = backdropBase)
                    }
                } else {
                    drawRect(color = backdropBase)
                }
            }
        }
        val mannequinImageModifier = if (fadeFootTipsForFootwear) {
            Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.Black,
                            0.910f to Color.Black,
                            0.942f to Color.Transparent,
                            1.0f to Color.Transparent,
                            startY = 0f,
                            endY = size.height.coerceAtLeast(1f),
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
        } else {
            Modifier.fillMaxSize()
        }

        Image(
            painter = painterResource(
                id = if (isDark) R.drawable.mannequin_dark_white else R.drawable.mannequin_light_black,
            ),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            colorFilter = mannequinTintFilter,
            modifier = mannequinImageModifier,
        )
    }
}

/**
 * Static 2:3 read-only layered mannequin view rendering [outfit] cutouts in anatomical z-order
 * (`Mannequin Base z=0 < Footwear z=1 < Bottom z=2 < Top z=3 < Layer z=4`) with weighted
 * layer-switch animations and optional shared-element hero transitions.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MannequinStage(
    outfit: OutfitCandidate,
    modifier: Modifier = Modifier,
    onGarmentClick: ((Garment) -> Unit)? = null,
    openLayerOverlay: Boolean = false,
    skinToneTint: Color? = null,
    enableSharedGarments: Boolean = false,
    sharedKeyPrefix: String? = null,
    dragHighlight: Float = 0f,
    stageSharedScope: SharedTransitionScope? = null,
    stageAnimatedScope: AnimatedVisibilityScope? = null,
    stageMorphKeyPrefix: String? = null,
) {
    val shouldShare = enableSharedGarments || !sharedKeyPrefix.isNullOrBlank()
    fun sharedKeyFor(garment: Garment): String? =
        if (shouldShare) atelierGarmentSharedKey(garment.id, sharedKeyPrefix) else null
    fun stageMorphKeyFor(garment: Garment): String? =
        if (!stageMorphKeyPrefix.isNullOrBlank()) {
            atelierStageMorphKey(stageMorphKeyPrefix, garment.slot.name, garment.id)
        } else {
            null
        }

    val prefersReducedMotion = rememberPrefersReducedMotion()
    var touchPoint by remember { mutableStateOf(Offset(0.5f, 0.44f)) }
    var isTouchActive by remember { mutableStateOf(false) }
    val touchIntensity by animateFloatAsState(
        targetValue = if (isTouchActive && !prefersReducedMotion) 1f else 0f,
        animationSpec = if (prefersReducedMotion) snap() else tween(durationMillis = 200),
        label = "mannequinStageTouchGlow",
    )

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(STAGE_ASPECT_RATIO)
            .clipToBounds()
            .pointerInput(prefersReducedMotion) {
                if (prefersReducedMotion) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val w = size.width.coerceAtLeast(1).toFloat()
                    val h = size.height.coerceAtLeast(1).toFloat()
                    touchPoint = Offset((down.position.x / w).coerceIn(0f, 1f), (down.position.y / h).coerceIn(0f, 1f))
                    isTouchActive = true
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val active = event.changes.firstOrNull { it.pressed } ?: break
                            touchPoint = Offset(
                                (active.position.x / w).coerceIn(0f, 1f),
                                (active.position.y / h).coerceIn(0f, 1f),
                            )
                        }
                    } finally {
                        isTouchActive = false
                    }
                }
            },
    ) {
        val density = LocalDensity.current
        val parallaxNorm by rememberGyroParallaxOffset()
        val stageW = if (maxWidth != Dp.Infinity) maxWidth else 220.dp
        val stageH = if (maxHeight != Dp.Infinity) maxHeight else 330.dp
        val stageWPx = with(density) { stageW.toPx() }
        val stageHPx = with(density) { stageH.toPx() }
        val parallaxPx = Offset(
            x = parallaxNorm.x * with(density) { 4.dp.toPx() },
            y = parallaxNorm.y * with(density) { 2.5.dp.toPx() },
        )

        // z = 0: Mannequin Base (0.03H..0.96H, fades bare toe tips cleanly under worn footwear)
        MannequinSilhouetteCanvas(
            skinToneTint = skinToneTint,
            fadeFootTipsForFootwear = true,
            tiltOffset = parallaxNorm,
            dragHighlight = dragHighlight,
            touchPoint = touchPoint,
            touchIntensity = touchIntensity,
            showStudioBackdrop = true,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .graphicsLayer {
                    translationX = parallaxPx.x * 0.25f
                    translationY = parallaxPx.y * 0.25f
                },
        )

        // z = 1: FOOTWEAR
        MannequinGarmentLayer(
            garment = outfit.footwear,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = false,
            parallaxOffsetProvider = { parallaxPx },
            exposeContentDescription = true,
            onClick = onGarmentClick?.let { cb -> { cb(outfit.footwear) } },
            sharedKey = sharedKeyFor(outfit.footwear),
            stageSharedScope = stageSharedScope,
            stageAnimatedScope = stageAnimatedScope,
            stageMorphKey = stageMorphKeyFor(outfit.footwear),
            animateSlotEntrance = true,
        )

        val onePiece = outfit.onePiece
        if (onePiece != null) {
            // z = 3: ONE_PIECE (spans torso + legs 0.17H..0.85H)
            MannequinGarmentLayer(
                garment = onePiece,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = false,
                parallaxOffsetProvider = { parallaxPx },
                exposeContentDescription = true,
                onClick = onGarmentClick?.let { cb -> { cb(onePiece) } },
                sharedKey = sharedKeyFor(onePiece),
                stageSharedScope = stageSharedScope,
                stageAnimatedScope = stageAnimatedScope,
                stageMorphKey = stageMorphKeyFor(onePiece),
                animateSlotEntrance = true,
            )
        } else {
            // z = 2: BOTTOM
            outfit.bottom?.let { bottom ->
                MannequinGarmentLayer(
                    garment = bottom,
                    stageW = stageW,
                    stageH = stageH,
                    stageWPx = stageWPx,
                    stageHPx = stageHPx,
                    openLayerOverlay = false,
                    parallaxOffsetProvider = { parallaxPx },
                    exposeContentDescription = true,
                    onClick = onGarmentClick?.let { cb -> { cb(bottom) } },
                    sharedKey = sharedKeyFor(bottom),
                    stageSharedScope = stageSharedScope,
                    stageAnimatedScope = stageAnimatedScope,
                    stageMorphKey = stageMorphKeyFor(bottom),
                    animateSlotEntrance = true,
                )
            }

            // z = 3: TOP
            outfit.top?.let { top ->
                MannequinGarmentLayer(
                    garment = top,
                    stageW = stageW,
                    stageH = stageH,
                    stageWPx = stageWPx,
                    stageHPx = stageHPx,
                    openLayerOverlay = false,
                    parallaxOffsetProvider = { parallaxPx },
                    exposeContentDescription = true,
                    onClick = onGarmentClick?.let { cb -> { cb(top) } },
                    sharedKey = sharedKeyFor(top),
                    stageSharedScope = stageSharedScope,
                    stageAnimatedScope = stageAnimatedScope,
                    stageMorphKey = stageMorphKeyFor(top),
                    animateSlotEntrance = true,
                )
            }
        }

        // z = 4: LAYER (optional)
        outfit.layer?.let { layer ->
            MannequinGarmentLayer(
                garment = layer,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = openLayerOverlay,
                parallaxOffsetProvider = { parallaxPx },
                exposeContentDescription = true,
                onClick = onGarmentClick?.let { cb -> { cb(layer) } },
                sharedKey = sharedKeyFor(layer),
                stageSharedScope = stageSharedScope,
                stageAnimatedScope = stageAnimatedScope,
                stageMorphKey = stageMorphKeyFor(layer),
                animateSlotEntrance = true,
            )
        }

        // z = 5: ACCESSORY (optional neck/hip/wrist accent overlay)
        outfit.accessory?.let { accessory ->
            MannequinGarmentLayer(
                garment = accessory,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = false,
                parallaxOffsetProvider = { parallaxPx },
                exposeContentDescription = true,
                onClick = onGarmentClick?.let { cb -> { cb(accessory) } },
                sharedKey = sharedKeyFor(accessory),
                stageSharedScope = stageSharedScope,
                stageAnimatedScope = stageAnimatedScope,
                stageMorphKey = stageMorphKeyFor(accessory),
                animateSlotEntrance = true,
            )
        }
    }
}

/**
 * Interactive 2:3 Mix-and-Match mannequin stage combining unclipped anatomical z-ordered cutouts
 * synced to slot [PagerState]s with stacked, non-overlapping [HorizontalPager] swipe bands
 * across either `(Layer, Top, Bottom, Footwear)` or `(Layer, OnePiece, Footwear)` plus optional `Accessory`.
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
    isOnePieceMode: Boolean = false,
    onePieceItems: List<Garment> = emptyList(),
    onePiecePagerState: PagerState? = null,
    onePieceLocked: Boolean = false,
    onToggleOnePieceLock: (() -> Unit)? = null,
    accessoryItems: List<Garment?> = emptyList(),
    accessoryPagerState: PagerState? = null,
) {
    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(STAGE_ASPECT_RATIO)
            .clipToBounds(),
    ) {
        val density = LocalDensity.current
        val prefersReducedMotion = rememberPrefersReducedMotion()
        val parallaxNorm by rememberGyroParallaxOffset()
        val activeDragFraction by remember(
            layerPagerState,
            topPagerState,
            bottomPagerState,
            onePiecePagerState,
            footwearPagerState,
            accessoryPagerState,
            isOnePieceMode,
        ) {
            derivedStateOf {
                val maxOffset = buildList {
                    add(abs(layerPagerState.currentPageOffsetFraction))
                    if (isOnePieceMode && onePiecePagerState != null) {
                        add(abs(onePiecePagerState.currentPageOffsetFraction))
                    } else {
                        add(abs(topPagerState.currentPageOffsetFraction))
                        add(abs(bottomPagerState.currentPageOffsetFraction))
                    }
                    add(abs(footwearPagerState.currentPageOffsetFraction))
                    if (accessoryPagerState != null) {
                        add(abs(accessoryPagerState.currentPageOffsetFraction))
                    }
                }.maxOrNull() ?: 0f
                val isDragging = layerPagerState.isScrollInProgress ||
                    footwearPagerState.isScrollInProgress ||
                    (isOnePieceMode && onePiecePagerState?.isScrollInProgress == true) ||
                    (!isOnePieceMode && (topPagerState.isScrollInProgress || bottomPagerState.isScrollInProgress)) ||
                    (accessoryPagerState?.isScrollInProgress == true)
                when {
                    maxOffset > 0.01f -> (0.35f + maxOffset * 1.3f).coerceIn(0f, 1f)
                    isDragging -> 0.45f
                    else -> 0f
                }
            }
        }
        val dragHighlight by animateFloatAsState(
            targetValue = activeDragFraction,
            animationSpec = if (prefersReducedMotion) {
                snap()
            } else {
                tween(durationMillis = 160, easing = FitFolioMotion.EditorialEase)
            },
            label = "studioDragHighlight",
        )
        if (accessoryPagerState != null) {
            PagerSnapHapticEffect(pagerState = accessoryPagerState)
        }
        val stageW = if (maxWidth != Dp.Infinity) maxWidth else 260.dp
        val stageH = if (maxHeight != Dp.Infinity) maxHeight else 390.dp
        val stageWPx = with(density) { stageW.toPx() }
        val stageHPx = with(density) { stageH.toPx() }

        // Layer A: Unclipped z-ordered mannequin + cutouts synced to PagerStates
        MannequinSilhouetteCanvas(
            skinToneTint = skinToneTint,
            fadeFootTipsForFootwear = true,
            tiltOffset = parallaxNorm,
            dragHighlight = dragHighlight,
            showStudioBackdrop = true,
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
        if (isOnePieceMode && onePiecePagerState != null) {
            StudioSyncedCutoutsForSlot(
                items = onePieceItems,
                pagerState = onePiecePagerState,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = false,
            )
        } else {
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
        }
        StudioSyncedCutoutsForSlot(
            items = layerItems,
            pagerState = layerPagerState,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = openLayerOverlay,
        )
        if (accessoryPagerState != null && accessoryItems.isNotEmpty()) {
            StudioSyncedCutoutsForSlot(
                items = accessoryItems,
                pagerState = accessoryPagerState,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = false,
                exposeContentDescription = true,
                layerTestTag = "studio_layer_ACCESSORY",
                zIndexOverride = 12f,
                onGarmentTap = onGarmentTap,
            )
        }

        // Layer B: Stacked, non-overlapping interactive HorizontalPager bands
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
            if (isOnePieceMode && onePiecePagerState != null && onToggleOnePieceLock != null) {
                StudioPagerBand(
                    slot = GarmentSlot.ONE_PIECE,
                    items = onePieceItems,
                    pagerState = onePiecePagerState,
                    locked = onePieceLocked,
                    onToggleLock = onToggleOnePieceLock,
                    nowEpochMs = nowEpochMs,
                    onGarmentTap = onGarmentTap,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.58f),
                )
            } else {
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
            }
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
    exposeContentDescription: Boolean = false,
    layerTestTag: String? = null,
    zIndexOverride: Float? = null,
    onGarmentTap: ((Garment) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val currentPage = pagerState.currentPage.coerceIn(0, items.lastIndex)
    val showNext by remember(pagerState, items.size) {
        derivedStateOf {
            pagerState.currentPageOffsetFraction > 0.001f &&
                pagerState.currentPage + 1 <= items.lastIndex
        }
    }
    val showPrev by remember(pagerState, items.size) {
        derivedStateOf {
            pagerState.currentPageOffsetFraction < -0.001f &&
                pagerState.currentPage - 1 >= 0
        }
    }

    items[currentPage]?.let { current ->
        MannequinGarmentLayer(
            garment = current,
            stageW = stageW,
            stageH = stageH,
            stageWPx = stageWPx,
            stageHPx = stageHPx,
            openLayerOverlay = openLayerOverlay,
            dragTranslationXProvider = { -pagerState.currentPageOffsetFraction * stageWPx * 0.92f },
            dragAlphaProvider = { (1f - abs(pagerState.currentPageOffsetFraction) * 0.38f).coerceIn(0.45f, 1f) },
            dragRotationYProvider = { (-pagerState.currentPageOffsetFraction * 14f).coerceIn(-16f, 16f) },
            dragScaleProvider = { (1f - abs(pagerState.currentPageOffsetFraction) * 0.08f).coerceIn(0.90f, 1f) },
            exposeContentDescription = exposeContentDescription,
            layerTestTag = layerTestTag,
            zIndexOverride = zIndexOverride,
            onClick = onGarmentTap?.let { tap -> { tap(current) } },
        )
    }

    if (showNext) {
        val nextIndex = (currentPage + 1).coerceAtMost(items.lastIndex)
        items[nextIndex]?.let { next ->
            MannequinGarmentLayer(
                garment = next,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = openLayerOverlay,
                dragTranslationXProvider = { (1f - pagerState.currentPageOffsetFraction) * stageWPx * 0.92f },
                dragAlphaProvider = { (0.65f + abs(pagerState.currentPageOffsetFraction) * 0.35f).coerceIn(0.45f, 1f) },
                dragRotationYProvider = { ((1f - pagerState.currentPageOffsetFraction) * 14f).coerceIn(-16f, 16f) },
                dragScaleProvider = { (1f - abs(1f - pagerState.currentPageOffsetFraction) * 0.08f).coerceIn(0.90f, 1f) },
                exposeContentDescription = false,
                onClick = null,
            )
        }
    } else if (showPrev) {
        val prevIndex = (currentPage - 1).coerceAtLeast(0)
        items[prevIndex]?.let { prev ->
            MannequinGarmentLayer(
                garment = prev,
                stageW = stageW,
                stageH = stageH,
                stageWPx = stageWPx,
                stageHPx = stageHPx,
                openLayerOverlay = openLayerOverlay,
                dragTranslationXProvider = { (-1f - pagerState.currentPageOffsetFraction) * stageWPx * 0.92f },
                dragAlphaProvider = { (0.65f + abs(pagerState.currentPageOffsetFraction) * 0.35f).coerceIn(0.45f, 1f) },
                dragRotationYProvider = { ((-1f - pagerState.currentPageOffsetFraction) * 14f).coerceIn(-16f, 16f) },
                dragScaleProvider = { (1f - abs(-1f - pagerState.currentPageOffsetFraction) * 0.08f).coerceIn(0.90f, 1f) },
                exposeContentDescription = false,
                onClick = null,
            )
        }
    }
}

/**
 * Renders a single [garment] inside its anatomical slot box on a 2:3 stage, combining off-main-thread
 * auto-trim/spine/rotation alignment with any explicit user [manualOverrideOffset] (or [Garment.mannequinOffset]).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MannequinGarmentLayer(
    garment: Garment,
    stageW: Dp,
    stageH: Dp,
    stageWPx: Float,
    stageHPx: Float,
    openLayerOverlay: Boolean,
    dragTranslationXProvider: () -> Float = { 0f },
    dragAlphaProvider: () -> Float = { 1f },
    dragRotationYProvider: () -> Float = { 0f },
    dragScaleProvider: () -> Float = { 1f },
    parallaxOffsetProvider: () -> Offset = { Offset.Zero },
    exposeContentDescription: Boolean = true,
    manualOverrideOffset: MannequinAnchorOffset? = null,
    preferAutoBestWhenIdentity: Boolean = manualOverrideOffset == null,
    layerTestTag: String? = null,
    zIndexOverride: Float? = null,
    onClick: (() -> Unit)? = null,
    sharedKey: String? = null,
    stageSharedScope: SharedTransitionScope? = null,
    stageAnimatedScope: AnimatedVisibilityScope? = null,
    stageMorphKey: String? = null,
    animateSlotEntrance: Boolean = false,
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val shouldAnimateEntrance = animateSlotEntrance && !prefersReducedMotion
    val slotEntranceScale = remember(garment.id, shouldAnimateEntrance) {
        Animatable(if (shouldAnimateEntrance) 0.95f else 1f)
    }
    LaunchedEffect(garment.id, shouldAnimateEntrance) {
        if (shouldAnimateEntrance) {
            slotEntranceScale.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 220, easing = FitFolioMotion.EditorialEase),
            )
        } else {
            slotEntranceScale.snapTo(1f)
        }
    }
    val anchor = mannequinSlotAnchorFor(garment.slot, garment.fit, garment.subCategory)
    val slotWidth = stageW * anchor.widthFraction
    val slotHeight = stageH * (anchor.yBottom - anchor.yTop)
    val xStart = (stageW * anchor.xCenterFraction - slotWidth * 0.5f)
        .coerceIn(0.dp, (stageW - slotWidth).coerceAtLeast(0.dp))
    val yTop = stageH * anchor.yTop
    val density = LocalDensity.current
    val slotWidthPx = with(density) { slotWidth.toPx() }
    val slotHeightPx = with(density) { slotHeight.toPx() }
    val slotAspect = (anchor.widthFraction * STAGE_ASPECT_RATIO) / (anchor.yBottom - anchor.yTop).coerceAtLeast(0.05f)

    val resolved = rememberResolvedMannequinSlotTransform(
        garment = garment,
        slotBoxAspect = slotAspect,
        manualOverrideOffset = manualOverrideOffset,
        preferAutoBestWhenIdentity = preferAutoBestWhenIdentity,
    )

    val layerShiftDp by animateDpAsState(
        targetValue = if (garment.slot == GarmentSlot.LAYER && openLayerOverlay) LAYER_OVERLAY_SHIFT_DP.dp else 0.dp,
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = FitFolioMotion.WeightedSpring.dampingRatio,
                stiffness = FitFolioMotion.WeightedSpring.stiffness,
                visibilityThreshold = Dp.VisibilityThreshold,
            )
        },
        label = "layerOverlayShift",
    )
    val layerAlpha by animateFloatAsState(
        targetValue = if (garment.slot == GarmentSlot.LAYER && openLayerOverlay) LAYER_OVERLAY_ALPHA else 1f,
        animationSpec = if (prefersReducedMotion) snap() else tween(durationMillis = 200, easing = FitFolioMotion.EditorialEase),
        label = "layerOverlayAlpha",
    )
    val layerShiftPx = with(density) { layerShiftDp.toPx() }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Box(
        modifier = Modifier
            .zIndex(zIndexOverride ?: anchor.zIndex)
            .offset(x = xStart, y = yTop)
            .size(width = slotWidth, height = slotHeight)
            .then(if (layerTestTag != null) Modifier.testTag(layerTestTag) else Modifier)
            .then(
                if (!stageMorphKey.isNullOrBlank()) {
                    Modifier.atelierStageMorphElement(
                        sharedKey = stageMorphKey,
                        sharedTransitionScope = stageSharedScope,
                        animatedVisibilityScope = stageAnimatedScope,
                        clipCornerRadius = 12.dp,
                    )
                } else {
                    Modifier
                },
            )
            .graphicsLayer {
                transformOrigin = TransformOrigin.Center
                val parallaxDepth = when {
                    anchor.zIndex >= 5f -> 1.35f
                    anchor.zIndex >= 4f -> 1.15f
                    anchor.zIndex >= 3f -> 0.85f
                    anchor.zIndex >= 2f -> 0.55f
                    else -> 0.35f
                }
                val gyroPx = parallaxOffsetProvider()
                translationX = (resolved.slotOffsetX * slotWidthPx) +
                    (resolved.stageOffsetX * stageWPx) +
                    layerShiftPx +
                    (gyroPx.x * parallaxDepth) +
                    dragTranslationXProvider()
                translationY = (resolved.slotOffsetY * slotHeightPx) +
                    (resolved.stageOffsetY * stageHPx) +
                    (gyroPx.y * parallaxDepth)
                val finalScale = resolved.scale * slotEntranceScale.value * dragScaleProvider()
                scaleX = finalScale
                scaleY = finalScale
                rotationZ = resolved.rotationDegrees
                val railRotY = if (prefersReducedMotion) 0f else dragRotationYProvider()
                rotationY = railRotY
                if (abs(railRotY) > 0.01f) {
                    cameraDistance = 14f * density.density
                }
                alpha = (layerAlpha * dragAlphaProvider()).coerceIn(0f, 1f)
            }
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
        contentAlignment = when (garment.slot) {
            GarmentSlot.FOOTWEAR -> Alignment.BottomCenter
            GarmentSlot.ACCESSORY -> Alignment.Center
            else -> Alignment.TopCenter
        },
    ) {
        CutoutImage(
            imageCutoutPath = garment.imageCutoutPath,
            contentDescription = if (exposeContentDescription) garment.name else null,
            slotFallback = garment.slot,
            cornerRadius = 0.dp,
            contentScale = ContentScale.Fit,
            showFrame = false,
            alignment = when (garment.slot) {
                GarmentSlot.FOOTWEAR -> Alignment.BottomCenter
                GarmentSlot.ACCESSORY -> Alignment.Center
                else -> Alignment.TopCenter
            },
            innerPadding = 0.dp,
            sharedKey = sharedKey,
            castShadow = true,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun PagerSnapHapticEffect(pagerState: PagerState) {
    val view = LocalView.current
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .drop(1)
            .collect {
                AtelierHaptics.segmentTick(view)
            }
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
    PagerSnapHapticEffect(pagerState = pagerState)
    val semantic = FitFolioThemeTokens.semantic
    val scope = rememberCoroutineScope()
    val safeIndex = if (items.isNotEmpty()) pagerState.currentPage.coerceIn(0, items.lastIndex) else -1
    val currentItem = if (safeIndex >= 0) items[safeIndex] else null
    val isCooldown = currentItem?.isOnCooldown(nowEpochMs) == true
    val canStepPrev = !locked && safeIndex > 0
    val canStepNext = !locked && safeIndex >= 0 && safeIndex < items.lastIndex

    Box(modifier = modifier) {
        val railIndicatorAlpha by animateFloatAsState(
            targetValue = if (pagerState.isScrollInProgress || abs(pagerState.currentPageOffsetFraction) > 0.01f) {
                0.78f
            } else {
                0.24f
            },
            animationSpec = tween(durationMillis = 160),
            label = "railIndicatorAlpha_${slot.name}",
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(14.dp)
                    .background(
                        color = semantic.bronzeAccent.copy(alpha = railIndicatorAlpha),
                        shape = CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(14.dp)
                    .background(
                        color = semantic.bronzeAccent.copy(alpha = railIndicatorAlpha),
                        shape = CircleShape,
                    ),
            )
        }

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
                if ((slot == GarmentSlot.LAYER || slot == GarmentSlot.ACCESSORY) && pageItem == null) {
                    Surface(
                        shape = CircleShape,
                        color = semantic.studioCard.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 44.dp),
                    ) {
                        Text(
                            text = if (slot == GarmentSlot.ACCESSORY) "No Accessory" else "No Layer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
            StudioControlButton(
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
            StudioControlButton(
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
                    painter = painterResource(R.drawable.ic_fitfolio_chevron_left),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // Right edge controls: Optional Laundry tag + Next (>) step button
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
                    shadowElevation = 0.dp,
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
            StudioControlButton(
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
                    painter = painterResource(R.drawable.ic_fitfolio_chevron_right),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun StudioControlButton(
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
        enabled -> semantic.studioCard.copy(alpha = 0.90f)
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
    val buttonShape = CircleShape

    Surface(
        shape = buttonShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor.copy(alpha = if (highlighted) 1f else 0.7f)),
        shadowElevation = if (enabled) 1.5.dp else 0.dp,
        modifier = modifier
            .size(34.dp)
            .clip(buttonShape)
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
