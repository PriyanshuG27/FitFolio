package com.fitfolio.core.ui.theme

import android.annotation.SuppressLint
import android.content.Context
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapTo
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.graphics.blur.BlurStop
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.components.displayName
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassReducedMotionPolicy
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

object FitFolioMotion {
    val ExpressiveSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 380f,
    )

    val TactileSpring = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 460f,
    )

    val EditorialEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    val SilkDrapeEase = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

    val MagneticSpring = spring<Float>(
        dampingRatio = 0.66f,
        stiffness = 420f,
    )

    val WeightedSpring = spring<Float>(
        dampingRatio = 0.86f,
        stiffness = 260f,
    )
}

/**
 * Checks Android's global animator duration scale safely (`ANIMATOR_DURATION_SCALE == 0f`)
 * so decorative motion respects reduced-motion accessibility settings.
 */
@Composable
fun rememberPrefersReducedMotion(): Boolean {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val readScale: () -> Boolean = {
        runCatching {
            Settings.Global.getFloat(
                resolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    var prefersReduced by remember(context) { mutableStateOf(readScale()) }
    DisposableEffect(resolver) {
        val uri = runCatching {
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        }.getOrNull()
        val observer = if (uri != null) {
            runCatching {
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        prefersReduced = readScale()
                    }
                }
            }.getOrNull()
        } else {
            null
        }
        if (uri != null && observer != null) {
            runCatching { resolver.registerContentObserver(uri, false, observer) }
        }
        onDispose {
            if (observer != null) {
                runCatching { resolver.unregisterContentObserver(observer) }
            }
        }
    }
    return prefersReduced
}

val LocalAtelierSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalAtelierAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }
val LocalAtelierHazeState = staticCompositionLocalOf<HazeState?> { null }

@Stable
class AtelierGlassSourceState internal constructor(
    internal val hazeState: HazeState,
)

@Composable
fun rememberAtelierScreenHazeState(): AtelierGlassSourceState {
    val raw = rememberHazeState()
    return remember(raw) { AtelierGlassSourceState(raw) }
}

fun Modifier.atelierGlassContentSource(state: AtelierGlassSourceState): Modifier =
    this.hazeSource(state = state.hazeState)

@Composable
fun ProvideAtelierHazeState(
    hazeState: AtelierGlassSourceState,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAtelierHazeState provides hazeState.hazeState, content = content)
}

/**
 * Deterministic hero transition key helper for garment cutouts across screens.
 */
fun atelierGarmentSharedKey(garmentId: String, prefix: String? = null): String =
    if (prefix.isNullOrBlank()) "garment_$garmentId" else "${prefix}_garment_$garmentId"

/**
 * Deterministic hero container-bounds key helper for grid-tile-to-detail transitions.
 */
fun atelierGarmentCardSharedKey(garmentId: String): String = "garment_card_$garmentId"

/**
 * Runtime check indicating whether Android 13+ AGSL [hazeGlass] refraction is supported.
 */
fun supportsAtelierGlass(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
    sdkInt >= Build.VERSION_CODES.TIRAMISU

/**
 * Wires full container-transform bounds transitions (`sharedBounds`) using
 * [FitFolioMotion.ExpressiveSpring] whenever shared transition scopes are active.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.atelierContainerBounds(
    sharedKey: String,
    clipCornerRadius: Dp = 20.dp,
): Modifier = if (sharedKey.isBlank()) {
    this
} else {
    composed {
        val sharedScope = LocalAtelierSharedTransitionScope.current
        val animatedScope = LocalAtelierAnimatedVisibilityScope.current
        if (sharedScope == null || animatedScope == null) {
            this
        } else {
            val prefersReducedMotion = rememberPrefersReducedMotion()
            val boundsTransform = remember(prefersReducedMotion) {
                BoundsTransform { _, _ ->
                    if (prefersReducedMotion) {
                        snap()
                    } else {
                        spring(
                            dampingRatio = FitFolioMotion.ExpressiveSpring.dampingRatio,
                            stiffness = FitFolioMotion.ExpressiveSpring.stiffness,
                            visibilityThreshold = Rect.VisibilityThreshold,
                        )
                    }
                }
            }
            with(sharedScope) {
                val contentState = rememberSharedContentState(key = sharedKey)
                this@composed.sharedBounds(
                    sharedContentState = contentState,
                    animatedVisibilityScope = animatedScope,
                    boundsTransform = boundsTransform,
                    clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(clipCornerRadius)),
                )
            }
        }
    }
}

fun atelierStageMorphKey(
    outfitKey: String,
    slotKey: String,
    garmentId: String,
): String = "atelier_stage_${outfitKey}_${slotKey}_$garmentId"

/**
 * Stage-isolated `sharedElement` morph modifier for Flat-Lay <-> Mannequin transitions inside
 * a local [SharedTransitionScope] (kept separate from root [LocalAtelierSharedTransitionScope]).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.atelierStageMorphElement(
    sharedKey: String,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    clipCornerRadius: Dp = 14.dp,
): Modifier = if (
    sharedKey.isBlank() ||
    sharedTransitionScope == null ||
    animatedVisibilityScope == null
) {
    this
} else {
    composed {
        val prefersReducedMotion = rememberPrefersReducedMotion()
        if (prefersReducedMotion) {
            this
        } else {
            val boundsTransform = remember {
                BoundsTransform { _, _ ->
                    spring(
                        dampingRatio = FitFolioMotion.ExpressiveSpring.dampingRatio,
                        stiffness = FitFolioMotion.ExpressiveSpring.stiffness,
                        visibilityThreshold = Rect.VisibilityThreshold,
                    )
                }
            }
            with(sharedTransitionScope) {
                val contentState = rememberSharedContentState(key = sharedKey)
                this@composed.sharedElement(
                    sharedContentState = contentState,
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = boundsTransform,
                    clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(clipCornerRadius)),
                )
            }
        }
    }
}

/**
 * Applies interactive `Haze 2.1.0` liquid-glass refraction when [LocalAtelierHazeState] is
 * provided on API 33+, falling back cleanly to a frosted studio card surface on older OS levels
 * or standalone previews/tests.
 */
fun Modifier.atelierGlassSurface(
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    tintColor: Color? = null,
    borderColor: Color? = null,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
    chromaticAberration: Float = 0.16f,
    specularIntensity: Float = 0.28f,
    enabled: Boolean = true,
): Modifier = if (!enabled) {
    this
} else {
    composed {
        val semantic = FitFolioThemeTokens.semantic
        val resolvedTint = tintColor ?: semantic.studioCard
        val resolvedBorder = borderColor ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        val hazeState = LocalAtelierHazeState.current
        val prefersReducedMotion = rememberPrefersReducedMotion()

        if (hazeState != null && supportsAtelierGlass()) {
            val glassStyle = remember(resolvedTint, shape, chromaticAberration, specularIntensity) {
                GlassStyle.regular.then {
                    shape(shape)
                    backgroundColor(resolvedTint.copy(alpha = 0.78f))
                    tint(resolvedTint.copy(alpha = 0.64f))
                    edgeSoftness(1.dp)
                    specularIntensity(specularIntensity)
                    chromaticAberrationStrength(chromaticAberration)
                    interactionLightRadiusFraction(0.45f)
                    pressed {
                        lightingIntensity(0.40f)
                        refractionMultiplier(1.12f)
                        whitePointDelta(0.05f)
                    }
                }
            }
            this
                .clip(shape)
                .hazeGlass(
                    input = HazeInput.Sources(state = hazeState),
                    style = glassStyle,
                    interactionSource = interactionSource,
                    interactionReducedMotionPolicy = if (prefersReducedMotion) {
                        GlassReducedMotionPolicy.Reduced
                    } else {
                        GlassReducedMotionPolicy.System
                    },
                )
                .border(1.dp, resolvedBorder.copy(alpha = 0.55f), shape)
        } else {
            this
                .clip(shape)
                .background(resolvedTint.copy(alpha = 0.94f))
                .border(1.dp, resolvedBorder, shape)
        }
    }
}

/**
 * Smoothly dissolves scrolled viewport content along its bottom edge using [BlendMode.DstIn]
 * so floating action bars and liquid-glass docks never slice hard across underlying cards.
 */
fun Modifier.editorialBottomEdgeFade(
    fadeHeight: Dp = 28.dp,
    enabled: Boolean = true,
): Modifier = if (!enabled || fadeHeight <= 0.dp) {
    this
} else {
    composed {
        val prefersReducedMotion = rememberPrefersReducedMotion()
        val density = LocalDensity.current
        val fadePx = with(density) { fadeHeight.toPx() }.coerceAtLeast(1f)
        if (prefersReducedMotion) {
            this
        } else {
            this
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val h = size.height
                    if (h > fadePx * 1.5f) {
                        val startStop = ((h - fadePx) / h).coerceIn(0.6f, 0.99f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Black,
                                startStop to Color.Black,
                                1f to Color.Transparent,
                                startY = 0f,
                                endY = h,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                }
        }
    }
}

/**
 * Wires shared element / shared bounds transitions using [FitFolioMotion.WeightedSpring]
 * whenever both [LocalAtelierSharedTransitionScope] and [LocalAtelierAnimatedVisibilityScope]
 * are provided; acts as a safe no-op otherwise.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.atelierSharedGarment(
    sharedKey: String,
    isBounds: Boolean = true,
): Modifier = if (sharedKey.isBlank()) {
    this
} else {
    composed {
        val sharedScope = LocalAtelierSharedTransitionScope.current
        val animatedScope = LocalAtelierAnimatedVisibilityScope.current
        if (sharedScope == null || animatedScope == null) {
            this
        } else {
            val prefersReducedMotion = rememberPrefersReducedMotion()
            val boundsTransform = remember(prefersReducedMotion) {
                BoundsTransform { _, _ ->
                    if (prefersReducedMotion) {
                        snap()
                    } else {
                        spring(
                            dampingRatio = FitFolioMotion.WeightedSpring.dampingRatio,
                            stiffness = FitFolioMotion.WeightedSpring.stiffness,
                            visibilityThreshold = Rect.VisibilityThreshold,
                        )
                    }
                }
            }
            with(sharedScope) {
                val contentState = rememberSharedContentState(key = sharedKey)
                if (isBounds) {
                    this@composed.sharedBounds(
                        sharedContentState = contentState,
                        animatedVisibilityScope = animatedScope,
                        boundsTransform = boundsTransform,
                    )
                } else {
                    this@composed.sharedElement(
                        sharedContentState = contentState,
                        animatedVisibilityScope = animatedScope,
                        boundsTransform = boundsTransform,
                    )
                }
            }
        }
    }
}

/**
 * Tactile spring compression on touch without triggering recomposition or intercepting clicks.
 */
fun Modifier.pressableScale(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
): Modifier = if (!enabled) {
    this
} else {
    composed {
        val prefersReducedMotion = rememberPrefersReducedMotion()
        if (prefersReducedMotion) {
            this
        } else {
            val scale = remember { Animatable(1f) }
            val scope = rememberCoroutineScope()
            val latestPressedScale by rememberUpdatedState(pressedScale)
            this
                .graphicsLayer {
                    val s = scale.value
                    scaleX = s
                    scaleY = s
                    val pressRange = (1f - latestPressedScale).coerceAtLeast(0.01f)
                    val pressProgress = ((1f - s) / pressRange).coerceIn(0f, 1f)
                    alpha = 1f - (pressProgress * 0.05f)
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        scope.launch {
                            scale.animateTo(latestPressedScale, FitFolioMotion.TactileSpring)
                        }
                        waitForUpOrCancellation(pass = PointerEventPass.Initial)
                        scope.launch {
                            scale.animateTo(1f, FitFolioMotion.MagneticSpring)
                        }
                    }
                }
        }
    }
}

/**
 * GPU-composited fade + soft upward float for editorial card reveals.
 */
@Composable
fun StaggeredEntrance(
    key: Any,
    modifier: Modifier = Modifier,
    index: Int = 0,
    content: @Composable () -> Unit,
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val progress = remember(key) { Animatable(if (prefersReducedMotion) 1f else 0f) }
    LaunchedEffect(key, prefersReducedMotion) {
        if (prefersReducedMotion) {
            progress.snapTo(1f)
        } else {
            val staggerDelay = (index.coerceIn(0, 5)) * 32
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 260,
                    delayMillis = staggerDelay,
                    easing = FitFolioMotion.EditorialEase,
                ),
            )
        }
    }
    Box(
        modifier = modifier.graphicsLayer {
            val v = progress.value
            alpha = 0.15f + (0.85f * v)
            translationY = (1f - v) * 18f
        },
    ) {
        content()
    }
}

/**
 * Material 3 Expressive polygon morphing loading indicator that automatically freezes to a static
 * frame when reduced-motion accessibility (`ANIMATOR_DURATION_SCALE == 0f`) is active.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AtelierLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    if (prefersReducedMotion) {
        LoadingIndicator(
            progress = { 0.35f },
            modifier = modifier,
            color = color,
            polygons = LoadingIndicatorDefaults.IndeterminateIndicatorPolygons,
        )
    } else {
        LoadingIndicator(
            modifier = modifier,
            color = color,
            polygons = LoadingIndicatorDefaults.IndeterminateIndicatorPolygons,
        )
    }
}

/**
 * Breathing studio ring indicator used during on-device segmentation, face analysis,
 * and store rack simulation.
 */
@Composable
fun AtelierPulseIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 92.dp,
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val pulse: Float
    val ringAlpha: Float
    if (prefersReducedMotion) {
        pulse = 0.94f
        ringAlpha = 0.30f
    } else {
        val infinite = rememberInfiniteTransition(label = "atelierPulse")
        val animatedPulse by infinite.animateFloat(
            initialValue = 0.76f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulseScale",
        )
        val animatedAlpha by infinite.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulseAlpha",
        )
        pulse = animatedPulse
        ringAlpha = animatedAlpha
    }
    val accent = MaterialTheme.colorScheme.tertiary
    val border = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val baseRadius = this.size.minDimension / 2.2f
            drawCircle(
                color = accent.copy(alpha = ringAlpha),
                radius = baseRadius * pulse,
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = border,
                radius = baseRadius * 0.78f,
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        AtelierLoadingIndicator(
            modifier = Modifier.size(size * 0.48f),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * Flat solid editorial skeleton shimmer surface powered by [rememberInfiniteTransition]
 * rectangle sweep during active loading states. Safe under Compose UI test clocks.
 */
@Composable
fun AtelierShimmerSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    baseColor: Color = FitFolioThemeTokens.semantic.cutoutStage,
    highlightColor: Color = FitFolioThemeTokens.semantic.studioCard,
    borderColor: Color = FitFolioThemeTokens.semantic.cutoutBorder,
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val sweepProgress: Float = if (prefersReducedMotion) {
        0.5f
    } else {
        val infinite = rememberInfiniteTransition(label = "atelierShimmer")
        val animatedSweep by infinite.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1450, easing = FitFolioMotion.SilkDrapeEase),
                repeatMode = RepeatMode.Restart,
            ),
            label = "shimmerSweep",
        )
        animatedSweep
    }
    val shape = RoundedCornerShape(cornerRadius)
    val bronzeTint = FitFolioThemeTokens.semantic.bronzeAccent

    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                drawRect(color = baseColor)
                val bandWidth = (size.width * 0.42f).coerceAtLeast(1f)
                val bandLeft = (size.width * sweepProgress) - (bandWidth * 0.5f)
                drawRect(
                    color = highlightColor.copy(alpha = 0.58f),
                    topLeft = Offset(bandLeft, 0f),
                    size = Size(bandWidth, size.height),
                )
                drawRect(
                    color = bronzeTint.copy(alpha = 0.08f),
                    topLeft = Offset(bandLeft + (bandWidth * 0.25f), 0f),
                    size = Size(bandWidth * 0.5f, size.height),
                )
                drawRect(
                    color = borderColor,
                    style = Stroke(width = 1.dp.toPx()),
                )
            },
    )
}

/**
 * Viewfinder imaging overlay featuring sharp corner reticle ticks and a sweeping vertical
 * solid bronze sweep band + laser line powered by [rememberInfiniteTransition].
 */
@Composable
fun AtelierScanVeil(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    accentColor: Color = FitFolioThemeTokens.semantic.bronzeAccent,
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val scanPosition: Float = if (prefersReducedMotion) {
        0.5f
    } else {
        val infinite = rememberInfiniteTransition(label = "atelierScanVeil")
        val animatedScan by infinite.animateFloat(
            initialValue = 0.08f,
            targetValue = 0.92f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1750, easing = FitFolioMotion.SilkDrapeEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "scanLaserX",
        )
        animatedScan
    }
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier.clip(shape),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val inset = 14.dp.toPx().coerceAtMost(min(w, h) * 0.2f)
            val tickLen = 16.dp.toPx().coerceAtMost(min(w, h) * 0.22f)
            val tickStroke = 1.5.dp.toPx()
            val tickColor = accentColor.copy(alpha = 0.85f)

            // Crisp hairline border wash
            drawRoundRect(
                color = accentColor.copy(alpha = 0.08f),
                cornerRadius = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )

            // Four architectural corner viewfinder L-ticks
            val corners = listOf(
                Triple(Offset(inset, inset), Offset(inset + tickLen, inset), Offset(inset, inset + tickLen)),
                Triple(Offset(w - inset, inset), Offset(w - inset - tickLen, inset), Offset(w - inset, inset + tickLen)),
                Triple(Offset(inset, h - inset), Offset(inset + tickLen, h - inset), Offset(inset, h - inset - tickLen)),
                Triple(Offset(w - inset, h - inset), Offset(w - inset - tickLen, h - inset), Offset(w - inset, h - inset - tickLen)),
            )
            for ((corner, horizEnd, vertEnd) in corners) {
                drawLine(
                    color = tickColor,
                    start = corner,
                    end = horizEnd,
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Square,
                )
                drawLine(
                    color = tickColor,
                    start = corner,
                    end = vertEnd,
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Square,
                )
            }

            // Sweeping vertical bronze imaging line + flat solid alpha band
            val laserX = (w * scanPosition).coerceIn(inset, (w - inset).coerceAtLeast(inset))
            val washHalfWidth = (w * 0.08f).coerceAtLeast(10.dp.toPx())
            val washLeft = (laserX - washHalfWidth).coerceAtLeast(inset)
            val washRight = (laserX + washHalfWidth).coerceAtMost((w - inset).coerceAtLeast(inset))
            drawRect(
                color = accentColor.copy(alpha = 0.10f),
                topLeft = Offset(washLeft, inset),
                size = Size(
                    width = (washRight - washLeft).coerceAtLeast(0f),
                    height = (h - inset * 2f).coerceAtLeast(0f),
                ),
            )
            drawLine(
                color = accentColor.copy(alpha = 0.92f),
                start = Offset(laserX, inset),
                end = Offset(laserX, (h - inset).coerceAtLeast(inset)),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Square,
            )
        }
    }
}

/**
 * Mechanical luxury counter that vertically rolls numeric transitions with
 * [FitFolioMotion.EditorialEase] while exposing a single merged string in semantics
 * (e.g., `"88 Match"`) so accessibility and UI tests remain rock solid.
 */
@Composable
fun EditorialRollingCounter(
    value: Int,
    modifier: Modifier = Modifier,
    suffix: String = "",
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    prefix: String = "",
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val counterStyle = remember(style) {
        style.copy(fontFeatureSettings = style.fontFeatureSettings ?: "tnum")
    }
    val fullText = "$prefix$value$suffix"

    Row(
        modifier = modifier.semantics {
            text = AnnotatedString(fullText)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (prefix.isNotEmpty()) {
            Text(
                text = prefix,
                style = counterStyle,
                color = color,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                if (prefersReducedMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val increasing = targetState >= initialState
                    val slideSpec = tween<IntOffset>(
                        durationMillis = 280,
                        easing = FitFolioMotion.EditorialEase,
                    )
                    val enterFade = tween<Float>(
                        durationMillis = 220,
                        easing = FitFolioMotion.EditorialEase,
                    )
                    val exitFade = tween<Float>(
                        durationMillis = 160,
                        easing = FitFolioMotion.EditorialEase,
                    )
                    val enter = slideInVertically(animationSpec = slideSpec) { height ->
                        if (increasing) height else -height
                    } + fadeIn(animationSpec = enterFade)
                    val exit = slideOutVertically(animationSpec = slideSpec) { height ->
                        if (increasing) -height else height
                    } + fadeOut(animationSpec = exitFade)
                    (enter togetherWith exit).using(SizeTransform(clip = true))
                }
            },
            label = "editorialRollingCounter",
            modifier = Modifier.clearAndSetSemantics {},
        ) { targetValue ->
            Text(
                text = targetValue.toString(),
                style = counterStyle,
                color = color,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        if (suffix.isNotEmpty()) {
            Text(
                text = suffix,
                style = counterStyle,
                color = color,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/**
 * Sleek segmented pill track (`!scrollable`) or horizontal tonal pill bar (`scrollable`)
 * that glides cleanly via [FitFolioMotion.MagneticSpring] without truncating tab labels.
 */
@Composable
fun EditorialUnderlinedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    optionTestTag: ((Int) -> String)? = null,
    scrollable: Boolean = false,
) {
    if (options.isEmpty()) return
    val view = LocalView.current
    val density = LocalDensity.current
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val safeSelectedIndex = selectedIndex.coerceIn(0, options.lastIndex)

    if (scrollable) {
        val activeColor = MaterialTheme.colorScheme.onSurface
        val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
        val tabBounds = remember(options.size) { mutableStateMapOf<Int, Pair<Float, Float>>() }
        var initialized by remember(options.size) { mutableStateOf(false) }
        var lastIndex by remember(options.size) { mutableIntStateOf(safeSelectedIndex) }
        val animX = remember(options.size) { Animatable(0f) }
        val animW = remember(options.size) { Animatable(0f) }

        val targetBounds = tabBounds[safeSelectedIndex]
        LaunchedEffect(safeSelectedIndex, targetBounds, prefersReducedMotion) {
            val bounds = targetBounds ?: return@LaunchedEffect
            val changed = lastIndex != safeSelectedIndex
            lastIndex = safeSelectedIndex
            if (!initialized || prefersReducedMotion || !changed) {
                animX.snapTo(bounds.first)
                animW.snapTo(bounds.second)
                initialized = true
            } else {
                launch { animX.animateTo(bounds.first, FitFolioMotion.MagneticSpring) }
                launch { animW.animateTo(bounds.second, FitFolioMotion.MagneticSpring) }
            }
        }

        Column(modifier = modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                val activeX = if (initialized) animX.value else (targetBounds?.first ?: 0f)
                val activeW = if (initialized) animW.value else (targetBounds?.second ?: 0f)

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    options.forEachIndexed { index, label ->
                        val isSelected = index == safeSelectedIndex
                        val textColor by animateColorAsState(
                            targetValue = if (isSelected) activeColor else inactiveColor,
                            animationSpec = if (prefersReducedMotion) snap() else tween(180, easing = FitFolioMotion.EditorialEase),
                            label = "underlineTabText_$index",
                        )
                        val tagModifier = optionTestTag?.invoke(index)?.let { Modifier.testTag(it) } ?: Modifier
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 38.dp)
                                .then(tagModifier)
                                .onPlaced { coords ->
                                    tabBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                                }
                                .selectable(
                                    selected = isSelected,
                                    role = Role.Tab,
                                    onClick = {
                                        AtelierHaptics.segmentTick(view)
                                        onSelectIndex(index)
                                    },
                                )
                                .pressableScale(pressedScale = 0.96f)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = textColor,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                if (activeW > 0f) {
                    val insetPx = with(density) { 10.dp.toPx() }
                    val baseBarW = (activeW - insetPx * 2f).coerceAtLeast(with(density) { 12.dp.toPx() })
                    val stretchPx = if (prefersReducedMotion) {
                        0f
                    } else {
                        (abs(animX.velocity) * 0.008f).coerceAtMost(with(density) { 18.dp.toPx() })
                    }
                    val barW = baseBarW + stretchPx
                    val barX = activeX + (activeW - barW) / 2f
                    val velocityFrac = if (prefersReducedMotion) 0f else (stretchPx / with(density) { 18.dp.toPx() }).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .offset { IntOffset(barX.roundToInt(), 0) }
                            .width(with(density) { barW.toDp() })
                            .height(2.5.dp)
                            .graphicsLayer {
                                scaleY = 1f - (velocityFrac * 0.20f)
                            }
                            .clip(CircleShape)
                            .background(semantic.bronzeAccent),
                    )
                }
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
        }
        return
    }

    val activeTextColor = MaterialTheme.colorScheme.onSurface
    val inactiveTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    val tabBounds = remember(options.size) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    var initialized by remember(options.size) { mutableStateOf(false) }
    var lastAnimatedIndex by remember(options.size) { mutableIntStateOf(safeSelectedIndex) }
    val animX = remember(options.size) { Animatable(0f) }
    val animW = remember(options.size) { Animatable(0f) }

    val targetBounds = tabBounds[safeSelectedIndex]
    LaunchedEffect(safeSelectedIndex, targetBounds, prefersReducedMotion) {
        val bounds = targetBounds ?: return@LaunchedEffect
        val indexChanged = lastAnimatedIndex != safeSelectedIndex
        lastAnimatedIndex = safeSelectedIndex
        if (!initialized || prefersReducedMotion || !indexChanged) {
            animX.snapTo(bounds.first)
            animW.snapTo(bounds.second)
            initialized = true
        } else {
            val springSpec = spring<Float>(
                dampingRatio = FitFolioMotion.MagneticSpring.dampingRatio,
                stiffness = FitFolioMotion.MagneticSpring.stiffness,
            )
            launch { animX.animateTo(bounds.first, springSpec) }
            launch { animW.animateTo(bounds.second, springSpec) }
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        shadowElevation = 0.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
        ) {
            val stretchTabs = constraints.hasFixedWidth
            val activeX = if (initialized) animX.value else (targetBounds?.first ?: 0f)
            val activeW = if (initialized) animW.value else (targetBounds?.second ?: 0f)
            val glideStretch = if (prefersReducedMotion) {
                0f
            } else {
                (abs(animX.velocity) / 2400f).coerceIn(0f, 1f)
            }

            if (activeW > 0f) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = semantic.studioCard,
                    shadowElevation = 1.5.dp,
                    modifier = Modifier
                        .zIndex(0f)
                        .offset { IntOffset(activeX.roundToInt(), 0) }
                        .width(with(density) { activeW.toDp() })
                        .height(36.dp)
                        .graphicsLayer {
                            scaleX = 1f + (glideStretch * 0.07f)
                            scaleY = 1f - (glideStretch * 0.05f)
                        },
                ) {}
            }

            Row(
                modifier = (if (stretchTabs) Modifier.fillMaxWidth() else Modifier).zIndex(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEachIndexed { index, label ->
                    val isSelected = index == safeSelectedIndex
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) activeTextColor else inactiveTextColor,
                        animationSpec = if (prefersReducedMotion) {
                            snap()
                        } else {
                            tween(durationMillis = 180, easing = FitFolioMotion.EditorialEase)
                        },
                        label = "segmentedTabText_$index",
                    )
                    val tagModifier = optionTestTag?.invoke(index)?.let { Modifier.testTag(it) } ?: Modifier
                    Box(
                        modifier = (if (stretchTabs) Modifier.weight(1f) else Modifier)
                            .height(36.dp)
                            .then(tagModifier)
                            .onPlaced { coords ->
                                tabBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                            }
                            .selectable(
                                selected = isSelected,
                                role = Role.Tab,
                                onClick = {
                                    AtelierHaptics.segmentTick(view)
                                    onSelectIndex(index)
                                },
                            )
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = textColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Architectural favorite toggle button (`4.dp` frame) with spring overshoot scale (`1f -> 1.28f -> 1f`),
 * expanding fading bronze frame ring, and [HapticFeedbackType.LongPress] feedback on favorite.
 */
@Composable
fun AtelierHeartBurstButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 38.dp,
    favoriteContentDescription: String = "Remove from favorites",
    unfavoriteContentDescription: String = "Save to favorites",
) {
    val semantic = FitFolioThemeTokens.semantic
    val context = LocalContext.current
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()

    val heartScale = remember { Animatable(1f) }
    val ringProgress = remember { Animatable(0f) }
    var previousFavorite by remember { mutableStateOf(isFavorite) }

    LaunchedEffect(isFavorite, prefersReducedMotion) {
        val toggledOn = !previousFavorite && isFavorite
        val toggledOff = previousFavorite && !isFavorite
        previousFavorite = isFavorite
        if (prefersReducedMotion) {
            heartScale.snapTo(1f)
            ringProgress.snapTo(0f)
        } else if (toggledOn) {
            launch {
                ringProgress.snapTo(0f)
                ringProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 420, easing = FitFolioMotion.EditorialEase),
                )
                ringProgress.snapTo(0f)
            }
            heartScale.animateTo(
                targetValue = 1.28f,
                animationSpec = spring(dampingRatio = 0.55f, stiffness = 620f),
            )
            heartScale.animateTo(
                targetValue = 1f,
                animationSpec = FitFolioMotion.MagneticSpring,
            )
        } else if (toggledOff) {
            heartScale.animateTo(0.88f, FitFolioMotion.TactileSpring)
            heartScale.animateTo(1f, FitFolioMotion.TactileSpring)
        }
    }

    val containerColor by animateColorAsState(
        targetValue = if (isFavorite) {
            semantic.bronzeSoft
        } else {
            semantic.studioCard
        },
        animationSpec = if (prefersReducedMotion) snap() else tween(180, easing = FitFolioMotion.EditorialEase),
        label = "heartBurstBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFavorite) {
            semantic.bronzeAccent.copy(alpha = 0.50f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        },
        animationSpec = if (prefersReducedMotion) snap() else tween(180, easing = FitFolioMotion.EditorialEase),
        label = "heartBurstBorder",
    )
    val buttonShape = CircleShape

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        val ring = ringProgress.value
        if (ring in 0.01f..0.99f) {
            val bronzeColor = semantic.bronzeAccent
            val sparkAccent = semantic.bronzeSoft
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseRadius = this.size.minDimension * 0.5f
                val radius = baseRadius + (6.dp.toPx() * ring)
                val alpha = ((1f - ring) * 0.65f).coerceIn(0f, 1f)
                drawCircle(
                    color = bronzeColor.copy(alpha = alpha),
                    radius = radius,
                    style = Stroke(width = ((1f - ring) * 2.0f + 0.6f).dp.toPx()),
                )
                val sparkCount = 6
                val sparkRadius = baseRadius + (10.dp.toPx() * ring)
                for (i in 0 until sparkCount) {
                    val angle = (i * (2.0 * Math.PI / sparkCount)) + (ring * 0.35)
                    val sx = center.x + (cos(angle) * sparkRadius).toFloat()
                    val sy = center.y + (sin(angle) * sparkRadius).toFloat()
                    drawCircle(
                        color = (if (i % 2 == 0) bronzeColor else sparkAccent).copy(alpha = alpha),
                        radius = ((1f - ring) * 1.9.dp.toPx()).coerceAtLeast(0.5f),
                        center = Offset(sx, sy),
                    )
                }
            }
        }

        Surface(
            onClick = {
                if (!isFavorite) {
                    AtelierHaptics.playFavoriteBloomSymphony(context, view)
                } else {
                    AtelierHaptics.segmentTick(view)
                }
                onToggle()
            },
            enabled = enabled,
            shape = buttonShape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 1.dp,
            modifier = modifier
                .size(size)
                .semantics { selected = isFavorite }
                .pressableScale(enabled = enabled, pressedScale = 0.90f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(
                        if (isFavorite) R.drawable.ic_fitfolio_heart_filled else R.drawable.ic_fitfolio_heart,
                    ),
                    contentDescription = if (isFavorite) {
                        favoriteContentDescription
                    } else {
                        unfavoriteContentDescription
                    },
                    tint = if (isFavorite) {
                        semantic.bronzeAccent
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .size(size * 0.52f)
                        .graphicsLayer {
                            val s = heartScale.value
                            scaleX = s
                            scaleY = s
                        },
                )
            }
        }
    }
}

/**
 * Calm editorial tabular counter (`01 / 06`) paired with an optional `2.dp` hairline progress bar
 * (`0.dp` radius, solid ink fill, zero dots, zero gradients).
 */
@Composable
fun EditorialPageCounter(
    pageCount: Int,
    currentPage: Int,
    modifier: Modifier = Modifier,
    currentPageOffsetFraction: Float = 0f,
    showProgressRule: Boolean = true,
) {
    if (pageCount <= 1) return
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val safePage = currentPage.coerceIn(0, pageCount - 1)
    val effectiveOffset = if (prefersReducedMotion) 0f else currentPageOffsetFraction
    val rawPos = (safePage + effectiveOffset).coerceIn(0f, (pageCount - 1).toFloat())
    val progressFraction = ((rawPos + 1f) / pageCount.toFloat()).coerceIn(0f, 1f)
    val label = String.format(Locale.US, "%02d / %02d", safePage + 1, pageCount)

    Column(
        modifier = modifier.semantics {
            contentDescription = "Page ${safePage + 1} of $pageCount"
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = FitFolioEditorialText.tabularSpec,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        if (showProgressRule) {
            val trackColor = MaterialTheme.colorScheme.outlineVariant
            val fillColor = MaterialTheme.colorScheme.primary
            val bronzeColor = FitFolioThemeTokens.semantic.bronzeAccent
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(4.dp)
                    .drawBehind {
                        val cy = size.height / 2f
                        val barH = 2.6.dp.toPx()
                        val barTop = cy - barH / 2f
                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset(0f, barTop),
                            size = Size(size.width, barH),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                        if (pageCount <= 16) {
                            for (i in 0 until pageCount) {
                                val frac = (i.toFloat() / (pageCount - 1).coerceAtLeast(1))
                                val tx = (size.width - 3.dp.toPx()) * frac + 1.5.dp.toPx()
                                drawCircle(
                                    color = (if (i == safePage) bronzeColor else trackColor.copy(alpha = 0.8f)),
                                    radius = if (i == safePage) 2.dp.toPx() else 1.dp.toPx(),
                                    center = Offset(tx, cy),
                                )
                            }
                        }
                        drawRoundRect(
                            color = fillColor,
                            topLeft = Offset(0f, barTop),
                            size = Size(size.width * progressFraction, barH),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                    },
            )
        }
    }
}

/**
 * Factual garment-grounded lookbook archetype naming & description derived deterministically
 * from an evaluated [OutfitCandidate].
 */
data class LookArchetype(
    val title: String,
    val subtitle: String,
)

object LookArchetypeNamer {

    fun describe(outfit: OutfitCandidate, lane: OccasionLane? = null): LookArchetype {
        val garments = outfit.garments()
        val allNeutral = garments.all { it.isNeutral }
        val maxFormality = garments.maxOf { it.formality }
        val allDark = garments.all {
            it.lightnessTier == LightnessTier.DARK ||
                it.primaryColor == ColorBucket.BLACK ||
                it.primaryColor == ColorBucket.CHARCOAL
        }
        val hasDenim = garments.any { it.isDenim }
        val hasAthletic = garments.any { it.fabric == FabricClass.POLY_ATHLETIC }
        val layer = outfit.layer
        val baseSummary = if (outfit.isOnePiece) {
            outfit.onePiece?.name ?: "One-piece"
        } else {
            "${outfit.top?.name ?: "Top"} + ${outfit.bottom?.name ?: "Bottom"}"
        }

        return when {
            lane == OccasionLane.GYM || hasAthletic -> LookArchetype(
                title = "Activewear Set",
                subtitle = "$baseSummary with ${outfit.footwear.name.lowercase()}.",
            )
            allDark && maxFormality >= 3 -> LookArchetype(
                title = "Dark Monochrome",
                subtitle = "$baseSummary in dark tones with ${outfit.footwear.name.lowercase()}.",
            )
            allNeutral && maxFormality >= 3 -> LookArchetype(
                title = "Tailored Neutrals",
                subtitle = buildNeutralSummary(outfit, baseSummary),
            )
            lane == OccasionLane.DATE || maxFormality >= 4 -> LookArchetype(
                title = "Evening Pairing",
                subtitle = "$baseSummary paired with ${outfit.footwear.name.lowercase()}.",
            )
            layer != null && layer.warmth.rank >= WarmthTier.MID.rank -> LookArchetype(
                title = "Layered ${layer.subCategory}",
                subtitle = "${layer.name} over $baseSummary.",
            )
            hasDenim -> LookArchetype(
                title = "Denim Pairing",
                subtitle = "$baseSummary with ${outfit.footwear.name.lowercase()}.",
            )
            allNeutral -> LookArchetype(
                title = "Neutral Basics",
                subtitle = "$baseSummary with ${outfit.footwear.name.lowercase()}.",
            )
        else -> {
                val focalPiece = outfit.onePiece ?: outfit.top ?: outfit.layer ?: outfit.footwear
                LookArchetype(
                    title = "${focalPiece.primaryColor.displayName()} Accent",
                    subtitle = "$baseSummary with ${outfit.footwear.name.lowercase()}.",
                )
            }
        }
    }

    private fun buildNeutralSummary(outfit: OutfitCandidate, baseSummary: String): String {
        val layerText = outfit.layer?.let { "topped with ${it.name.lowercase()}." }
            ?: "paired with ${outfit.footwear.name.lowercase()}."
        return "$baseSummary, $layerText"
    }
}

/**
 * Platform-differentiated haptic feedback engine combining native `View.performHapticFeedback`
 * semantic constants (`CONFIRM`, `REJECT`, `SEGMENT_TICK`, `TOGGLE_ON`, `GESTURE_START`) with
 * API 31+ `VibrationEffect.Composition` tactile symphonies (`PRIMITIVE_LOW_TICK`, `PRIMITIVE_QUICK_RISE`,
 * `PRIMITIVE_SPIN`, `PRIMITIVE_THUD`) and safe fallbacks across all Android API levels and unit tests.
 */
enum class AtelierHapticSymphony {
    OUTFIT_LOGGED,
    WARDROBE_SHUFFLE,
    SCAN_LOCK,
    FAVORITE_BLOOM,
    CAPSULE_READY,
}

object AtelierHaptics {
    @SuppressLint("InlinedApi")
    fun resolveConfirmConstant(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }

    @SuppressLint("InlinedApi")
    fun resolveRejectConstant(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }

    @SuppressLint("InlinedApi")
    fun resolveSegmentTickConstant(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }

    @SuppressLint("InlinedApi")
    fun resolveSegmentFrequentTickConstant(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }

    @SuppressLint("InlinedApi")
    fun resolveToggleConstant(checked: Boolean, sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (checked) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }

    @SuppressLint("InlinedApi")
    fun resolveGestureStartConstant(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.GESTURE_START
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }

    @SuppressLint("InlinedApi")
    fun resolveGestureEndConstant(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.GESTURE_END
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }

    fun confirm(view: View) {
        view.performHapticFeedback(resolveConfirmConstant())
    }

    fun reject(view: View) {
        view.performHapticFeedback(resolveRejectConstant())
    }

    fun segmentTick(view: View) {
        view.performHapticFeedback(resolveSegmentTickConstant())
    }

    fun segmentFrequentTick(view: View) {
        view.performHapticFeedback(resolveSegmentFrequentTickConstant())
    }

    fun toggle(view: View, checked: Boolean) {
        view.performHapticFeedback(resolveToggleConstant(checked))
    }

    fun gestureStart(view: View) {
        view.performHapticFeedback(resolveGestureStartConstant())
    }

    fun gestureEnd(view: View) {
        view.performHapticFeedback(resolveGestureEndConstant())
    }

    /**
     * Resolves the ordered API 31+ `VibrationEffect.Composition` primitive IDs for [symphony].
     */
    @SuppressLint("InlinedApi")
    fun requiredPrimitivesFor(symphony: AtelierHapticSymphony): IntArray = when (symphony) {
        AtelierHapticSymphony.OUTFIT_LOGGED -> intArrayOf(
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
            VibrationEffect.Composition.PRIMITIVE_THUD,
        )
        AtelierHapticSymphony.WARDROBE_SHUFFLE -> intArrayOf(
            VibrationEffect.Composition.PRIMITIVE_SPIN,
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
        )
        AtelierHapticSymphony.SCAN_LOCK -> intArrayOf(
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
        )
        AtelierHapticSymphony.FAVORITE_BLOOM -> intArrayOf(
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
        )
        AtelierHapticSymphony.CAPSULE_READY -> intArrayOf(
            VibrationEffect.Composition.PRIMITIVE_SPIN,
            VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
            VibrationEffect.Composition.PRIMITIVE_THUD,
        )
    }

    /**
     * Plays a hardware-accelerated multi-primitive [AtelierHapticSymphony] using API 36+ PWLE
     * envelope contours (`BasicEnvelopeBuilder`) when supported, falling back to API 31+
     * `VibrationEffect.Composition` primitives, and finally [view]'s native semantic constant.
     */
    @SuppressLint("MissingPermission", "InlinedApi")
    fun playSymphony(
        context: Context,
        view: View?,
        symphony: AtelierHapticSymphony,
    ): Boolean {
        val touchHapticsEnabled = runCatching {
            @Suppress("DEPRECATION")
            val settingKey = Settings.System.HAPTIC_FEEDBACK_ENABLED
            Settings.System.getInt(
                context.contentResolver,
                settingKey,
                1,
            ) == 1
        }.getOrDefault(true)
        if (!touchHapticsEnabled) return false

        if (Build.VERSION.SDK_INT >= 36) {
            val vibrator = resolveVibrator(context)
            val envelopeSupported = runCatching {
                vibrator != null && vibrator.hasVibrator() && vibrator.areEnvelopeEffectsSupported()
            }.getOrDefault(false)
            if (envelopeSupported && vibrator != null) {
                val playedEnvelope = runCatching {
                    val effect = buildEnvelopeEffect(symphony)
                    val attrs = VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_TOUCH)
                        .build()
                    vibrator.vibrate(effect, attrs)
                    true
                }.getOrDefault(false)
                if (playedEnvelope) return true
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibrator = resolveVibrator(context)
            val primitives = requiredPrimitivesFor(symphony)
            val supported = runCatching {
                vibrator != null &&
                    vibrator.hasVibrator() &&
                    vibrator.areAllPrimitivesSupported(*primitives)
            }.getOrDefault(false)

            if (supported && vibrator != null) {
                val played = runCatching {
                    val effect = buildCompositionEffect(symphony)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val attrs = VibrationAttributes.Builder()
                            .setUsage(VibrationAttributes.USAGE_TOUCH)
                            .build()
                        vibrator.vibrate(effect, attrs)
                    } else {
                        vibrator.vibrate(effect)
                    }
                    true
                }.getOrDefault(false)
                if (played) return true
            }
        }

        if (view != null) {
            when (symphony) {
                AtelierHapticSymphony.OUTFIT_LOGGED,
                AtelierHapticSymphony.SCAN_LOCK,
                AtelierHapticSymphony.FAVORITE_BLOOM,
                AtelierHapticSymphony.CAPSULE_READY,
                -> confirm(view)
                AtelierHapticSymphony.WARDROBE_SHUFFLE -> segmentTick(view)
            }
            return true
        }
        return false
    }

    fun playOutfitLoggedSymphony(context: Context, view: View?): Boolean =
        playSymphony(context, view, AtelierHapticSymphony.OUTFIT_LOGGED)

    fun playWardrobeShuffleSymphony(context: Context, view: View?): Boolean =
        playSymphony(context, view, AtelierHapticSymphony.WARDROBE_SHUFFLE)

    fun playScanLockSymphony(context: Context, view: View?): Boolean =
        playSymphony(context, view, AtelierHapticSymphony.SCAN_LOCK)

    fun playFavoriteBloomSymphony(context: Context, view: View?): Boolean =
        playSymphony(context, view, AtelierHapticSymphony.FAVORITE_BLOOM)

    fun playCapsuleReadySymphony(context: Context, view: View?): Boolean =
        playSymphony(context, view, AtelierHapticSymphony.CAPSULE_READY)

    @SuppressLint("NewApi")
    private fun buildEnvelopeEffect(symphony: AtelierHapticSymphony): VibrationEffect {
        val builder = VibrationEffect.BasicEnvelopeBuilder()
        when (symphony) {
            AtelierHapticSymphony.OUTFIT_LOGGED -> {
                builder
                    .setInitialSharpness(0.35f)
                    .addControlPoint(0.75f, 0.72f, 22L)
                    .addControlPoint(0.18f, 0.28f, 34L)
                    .addControlPoint(0.92f, 0.55f, 26L)
                    .addControlPoint(0.0f, 0.20f, 36L)
            }
            AtelierHapticSymphony.WARDROBE_SHUFFLE -> {
                builder
                    .setInitialSharpness(0.45f)
                    .addControlPoint(0.62f, 0.65f, 28L)
                    .addControlPoint(0.25f, 0.38f, 24L)
                    .addControlPoint(0.0f, 0.25f, 22L)
            }
            AtelierHapticSymphony.SCAN_LOCK -> {
                builder
                    .setInitialSharpness(0.50f)
                    .addControlPoint(0.48f, 0.60f, 18L)
                    .addControlPoint(0.84f, 0.85f, 24L)
                    .addControlPoint(0.0f, 0.40f, 20L)
            }
            AtelierHapticSymphony.FAVORITE_BLOOM -> {
                builder
                    .setInitialSharpness(0.40f)
                    .addControlPoint(0.55f, 0.70f, 18L)
                    .addControlPoint(0.82f, 0.88f, 26L)
                    .addControlPoint(0.0f, 0.45f, 28L)
            }
            AtelierHapticSymphony.CAPSULE_READY -> {
                builder
                    .setInitialSharpness(0.30f)
                    .addControlPoint(0.65f, 0.55f, 28L)
                    .addControlPoint(0.90f, 0.78f, 32L)
                    .addControlPoint(0.0f, 0.30f, 38L)
            }
        }
        return builder.build()
    }

    @SuppressLint("InlinedApi")
    private fun buildCompositionEffect(symphony: AtelierHapticSymphony): VibrationEffect {
        val builder = VibrationEffect.startComposition()
        when (symphony) {
            AtelierHapticSymphony.OUTFIT_LOGGED -> {
                builder
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.55f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.78f, 40)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.95f, 24)
            }
            AtelierHapticSymphony.WARDROBE_SHUFFLE -> {
                builder
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SPIN, 0.80f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.60f, 34)
            }
            AtelierHapticSymphony.SCAN_LOCK,
            AtelierHapticSymphony.FAVORITE_BLOOM,
            -> {
                builder
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.50f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.85f, 28)
            }
            AtelierHapticSymphony.CAPSULE_READY -> {
                builder
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SPIN, 0.65f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.80f, 24)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.90f, 20)
            }
        }
        return builder.compose()
    }

    @SuppressLint("InlinedApi")
    private fun resolveVibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()
}

const val GYRO_MAX_TILT_DEGREES = 4f
const val GYRO_EMA_ALPHA = 0.12f
private val GYRO_MAX_TILT_RADIANS = Math.toRadians(GYRO_MAX_TILT_DEGREES.toDouble()).toFloat()

/**
 * Clamps relative roll/pitch radians strictly within `[-4°, +4°]`, normalizes into `[-1f..1f]`,
 * and applies exponential moving average smoothing (`alpha = 0.12f`).
 */
fun clampAndNormalizeGyroTilt(
    deltaRollRad: Float,
    deltaPitchRad: Float,
    previousNormalized: Offset = Offset.Zero,
    alpha: Float = GYRO_EMA_ALPHA,
): Offset {
    val maxRad = GYRO_MAX_TILT_RADIANS.coerceAtLeast(1e-4f)
    val targetX = (deltaRollRad.coerceIn(-maxRad, maxRad) / maxRad).coerceIn(-1f, 1f)
    val targetY = (deltaPitchRad.coerceIn(-maxRad, maxRad) / maxRad).coerceIn(-1f, 1f)
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    return Offset(
        x = (previousNormalized.x + (targetX - previousNormalized.x) * clampedAlpha).coerceIn(-1f, 1f),
        y = (previousNormalized.y + (targetY - previousNormalized.y) * clampedAlpha).coerceIn(-1f, 1f),
    )
}

/**
 * Converts normalized `[-1f..1f]` gyro parallax into clamped `[-4°, +4°]` physical tilt degrees.
 */
fun gyroParallaxToTiltDegrees(normalizedParallax: Offset): Offset = Offset(
    x = normalizedParallax.x.coerceIn(-1f, 1f) * GYRO_MAX_TILT_DEGREES,
    y = normalizedParallax.y.coerceIn(-1f, 1f) * GYRO_MAX_TILT_DEGREES,
)

/**
 * Low-pass rotation-vector parallax offset (`[-1f..1f]` normalized from `[-4°, +4°]` tilt with
 * EMA `alpha = 0.12f`) strictly active while the lifecycle is `STARTED` and automatically zeroed
 * when reduced motion is preferred or on devices without motion sensors.
 */
@Composable
fun rememberGyroParallaxOffset(enabled: Boolean = true): State<Offset> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val parallaxState = remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(context, lifecycleOwner, enabled, prefersReducedMotion) {
        if (!enabled || prefersReducedMotion) {
            parallaxState.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }
        val sensorManager = runCatching {
            context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }.getOrNull()
        val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sensorManager == null || rotationSensor == null) {
            parallaxState.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }

        val rotationMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        var baselineRoll: Float? = null
        var baselinePitch: Float? = null
        var smoothed = Offset.Zero
        var registered = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size < 3) return
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                val pitch = orientationAngles[1]
                val roll = orientationAngles[2]
                val refPitch = baselinePitch ?: pitch.also { baselinePitch = it }
                val refRoll = baselineRoll ?: roll.also { baselineRoll = it }
                val next = clampAndNormalizeGyroTilt(
                    deltaRollRad = roll - refRoll,
                    deltaPitchRad = pitch - refPitch,
                    previousNormalized = smoothed,
                    alpha = GYRO_EMA_ALPHA,
                )
                if (abs(next.x - smoothed.x) > 0.001f || abs(next.y - smoothed.y) > 0.001f) {
                    smoothed = next
                    parallaxState.value = next
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val registerIfStarted = {
            if (!registered && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                registered = sensorManager.registerListener(
                    listener,
                    rotationSensor,
                    SensorManager.SENSOR_DELAY_UI,
                )
            }
        }
        val unregister = {
            if (registered) {
                sensorManager.unregisterListener(listener)
                registered = false
            }
            baselineRoll = null
            baselinePitch = null
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> registerIfStarted()
                Lifecycle.Event.ON_STOP -> unregister()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        registerIfStarted()

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }

    return parallaxState
}

/**
 * Exposes clamped `[-4°, +4°]` physical tilt degrees backed by [rememberGyroParallaxOffset].
 */
@Composable
fun rememberGyroTiltDegrees(enabled: Boolean = true): State<Offset> {
    val parallax by rememberGyroParallaxOffset(enabled = enabled)
    return remember {
        derivedStateOf { gyroParallaxToTiltDegrees(parallax) }
    }
}

/**
 * Builds validated vertical [BlurStop] gradients for [editorialScrollEdgeBlur].
 */
fun buildEditorialScrollEdgeBlurStops(
    scrollProgress: Float = 1f,
    topBlurRadius: Dp = 10.dp,
    bottomBlurRadius: Dp = 0.dp,
    edgeFraction: Float = 0.08f,
): List<BlurStop> {
    val intensity = scrollProgress.coerceIn(0f, 1f)
    val topDp = (topBlurRadius.value * intensity).coerceAtLeast(0f).dp
    val bottomDp = (bottomBlurRadius.value * intensity).coerceAtLeast(0f).dp
    val clampedEdge = edgeFraction.coerceIn(0.02f, 0.40f)
    return buildList {
        add(BlurStop(0f, topDp))
        add(BlurStop(clampedEdge, 0.dp))
        if (bottomDp > 0.1.dp) {
            add(BlurStop(1f - clampedEdge, 0.dp))
            add(BlurStop(1f, bottomDp))
        } else {
            add(BlurStop(1f, 0.dp))
        }
    }
}

/**
 * Progressive edge blur built on Compose 1.13 [BlurRadiusSpec.verticalGradient] + [Modifier.blur],
 * gated safely to API 31+ (`Build.VERSION_CODES.S`) with clean no-op fallbacks on API 24–30
 * and whenever reduced-motion accessibility is enabled.
 */
fun Modifier.editorialScrollEdgeBlur(
    enabled: Boolean = true,
    scrollProgress: Float = 1f,
    topBlurRadius: Dp = 10.dp,
    bottomBlurRadius: Dp = 0.dp,
    edgeFraction: Float = 0.08f,
): Modifier = if (!enabled) {
    this
} else {
    composed {
        val prefersReducedMotion = rememberPrefersReducedMotion()
        val intensity = scrollProgress.coerceIn(0f, 1f)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || prefersReducedMotion || intensity <= 0.01f) {
            this
        } else {
            val stops = remember(intensity, topBlurRadius, bottomBlurRadius, edgeFraction) {
                buildEditorialScrollEdgeBlurStops(
                    scrollProgress = intensity,
                    topBlurRadius = topBlurRadius,
                    bottomBlurRadius = bottomBlurRadius,
                    edgeFraction = edgeFraction,
                )
            }
            if (stops.all { it.radius <= 0.1.dp }) {
                this
            } else {
                this.blur {
                    blurRadiusSpec = BlurRadiusSpec.verticalGradient(stops)
                    edgeTreatment = BlurredEdgeTreatment.Rectangle
                }
            }
        }
    }
}

const val HEADLINE_MIN_FONT_WEIGHT = 350
const val HEADLINE_MAX_FONT_WEIGHT = 650

/**
 * Deterministically interpolates headline [FontWeight] across `[350..650]` for a normalized
 * `[0f..1f]` scroll fraction, locking to [minWeight] when [prefersReducedMotion] is active.
 */
fun interpolateHeadlineFontWeight(
    scrollFraction: Float,
    prefersReducedMotion: Boolean = false,
    minWeight: Int = HEADLINE_MIN_FONT_WEIGHT,
    maxWeight: Int = HEADLINE_MAX_FONT_WEIGHT,
): FontWeight {
    val low = minOf(minWeight, maxWeight).coerceIn(1, 1000)
    val high = maxOf(minWeight, maxWeight).coerceIn(1, 1000)
    if (prefersReducedMotion) return FontWeight(low)
    val t = scrollFraction.coerceIn(0f, 1f)
    val weight = (minWeight + (maxWeight - minWeight) * t).roundToInt().coerceIn(low, high)
    return FontWeight(weight)
}

/**
 * Animates variable [FontWeight] cleanly across `FontWeight(350)..FontWeight(650)` on normalized
 * scroll fraction while respecting [rememberPrefersReducedMotion].
 */
@Composable
fun rememberScrollInterpolatedHeadlineWeight(
    scrollFraction: Float,
    minWeight: Int = HEADLINE_MIN_FONT_WEIGHT,
    maxWeight: Int = HEADLINE_MAX_FONT_WEIGHT,
): FontWeight {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    return remember(scrollFraction, prefersReducedMotion, minWeight, maxWeight) {
        interpolateHeadlineFontWeight(
            scrollFraction = scrollFraction,
            prefersReducedMotion = prefersReducedMotion,
            minWeight = minWeight,
            maxWeight = maxWeight,
        )
    }
}

/**
 * Pixel-offset overload converting scroll offset (`0f..maxScrollPx`) into `[350..650]` [FontWeight].
 */
@Composable
fun rememberScrollInterpolatedHeadlineWeight(
    scrollOffsetPx: Float,
    maxScrollPx: Float = 180f,
    minWeight: Int = HEADLINE_MIN_FONT_WEIGHT,
    maxWeight: Int = HEADLINE_MAX_FONT_WEIGHT,
): FontWeight {
    val fraction = if (maxScrollPx <= 0f) 0f else (scrollOffsetPx / maxScrollPx).coerceIn(0f, 1f)
    return rememberScrollInterpolatedHeadlineWeight(
        scrollFraction = fraction,
        minWeight = minWeight,
        maxWeight = maxWeight,
    )
}

/**
 * Returns a [TextStyle] whose [FontWeight] interpolates smoothly across `[350..650]` with scroll.
 */
@Composable
fun TextStyle.withScrollInterpolatedWeight(
    scrollFraction: Float,
    minWeight: Int = HEADLINE_MIN_FONT_WEIGHT,
    maxWeight: Int = HEADLINE_MAX_FONT_WEIGHT,
): TextStyle {
    val weight = rememberScrollInterpolatedHeadlineWeight(
        scrollFraction = scrollFraction,
        minWeight = minWeight,
        maxWeight = maxWeight,
    )
    return remember(this, weight) { copy(fontWeight = weight) }
}

/**
 * Anchors for horizontal lookbook card-deck swipe physics built on Foundation [AnchoredDraggableState].
 */
enum class EditorialDeckAnchor {
    DISMISS_LEFT,
    REST,
    CONFIRM_RIGHT,
}

/**
 * State wrapper holding a Foundation [AnchoredDraggableState] for lookbook card-deck swipe physics
 * (pure horizontal translation + subtle scale/alpha settle, zero 3D perspective tilt wobble).
 */
@Stable
class EditorialDeckDragState(
    val anchoredState: AnchoredDraggableState<EditorialDeckAnchor>,
) {
    val currentValue: EditorialDeckAnchor
        get() = anchoredState.currentValue

    val settledValue: EditorialDeckAnchor
        get() = anchoredState.settledValue

    val targetValue: EditorialDeckAnchor
        get() = anchoredState.targetValue

    val offsetPx: Float
        get() = if (anchoredState.offset.isNaN()) 0f else anchoredState.offset

    fun dragFraction(travelPx: Float): Float =
        if (travelPx <= 0f) 0f else (offsetPx / travelPx).coerceIn(-1f, 1f)

    suspend fun snapToRest() {
        anchoredState.snapTo(EditorialDeckAnchor.REST)
    }

    suspend fun animateTo(
        target: EditorialDeckAnchor,
        animationSpec: AnimationSpec<Float> = FitFolioMotion.ExpressiveSpring,
    ) {
        anchoredState.animateTo(target, animationSpec)
    }
}

@Composable
fun rememberEditorialDeckDragState(
    initialValue: EditorialDeckAnchor = EditorialDeckAnchor.REST,
): EditorialDeckDragState = remember(initialValue) {
    EditorialDeckDragState(
        anchoredState = AnchoredDraggableState(initialValue = initialValue),
    )
}

/**
 * Applies Foundation [AnchoredDraggableState] + [DraggableAnchors] + [anchoredDraggable] lookbook
 * card-deck swipe physics with damped spring settling and zero 3D perspective tilt.
 */
fun Modifier.editorialCardDeckSwipe(
    state: EditorialDeckDragState,
    enabled: Boolean = true,
    swipeThresholdFraction: Float = 0.38f,
    maxTravelDp: Dp = 220.dp,
    onSwipeDismissLeft: (() -> Unit)? = null,
    onSwipeConfirmRight: (() -> Unit)? = null,
): Modifier = if (!enabled) {
    this
} else {
    composed {
        val prefersReducedMotion = rememberPrefersReducedMotion()
        val density = LocalDensity.current
        val fallbackTravelPx = with(density) { maxTravelDp.toPx().coerceAtLeast(120f) }
        var containerWidthPx by remember { mutableFloatStateOf(0f) }
        val travelPx = if (containerWidthPx > 0f) {
            (containerWidthPx * 0.65f).coerceAtLeast(120f)
        } else {
            fallbackTravelPx
        }

        val anchors = remember(travelPx) {
            DraggableAnchors {
                EditorialDeckAnchor.DISMISS_LEFT at -travelPx
                EditorialDeckAnchor.REST at 0f
                EditorialDeckAnchor.CONFIRM_RIGHT at travelPx
            }
        }

        LaunchedEffect(state.anchoredState, anchors) {
            val preserved = if (anchors.hasPositionFor(state.anchoredState.currentValue)) {
                state.anchoredState.currentValue
            } else {
                EditorialDeckAnchor.REST
            }
            state.anchoredState.updateAnchors(anchors, preserved)
        }

        val latestDismissLeft by rememberUpdatedState(onSwipeDismissLeft)
        val latestConfirmRight by rememberUpdatedState(onSwipeConfirmRight)
        LaunchedEffect(state.anchoredState) {
            snapshotFlow { state.settledValue }
                .distinctUntilChanged()
                .collect { settled ->
                    when (settled) {
                        EditorialDeckAnchor.DISMISS_LEFT -> {
                            latestDismissLeft?.let { callback ->
                                callback()
                                state.snapToRest()
                            }
                        }
                        EditorialDeckAnchor.CONFIRM_RIGHT -> {
                            latestConfirmRight?.let { callback ->
                                callback()
                                state.snapToRest()
                            }
                        }
                        EditorialDeckAnchor.REST -> Unit
                    }
                }
        }

        val snapSpec: AnimationSpec<Float> = if (prefersReducedMotion) {
            snap()
        } else {
            FitFolioMotion.ExpressiveSpring
        }
        val clampedThreshold = swipeThresholdFraction.coerceIn(0.2f, 0.75f)
        val flingBehavior = AnchoredDraggableDefaults.flingBehavior(
            state = state.anchoredState,
            positionalThreshold = { totalDistance -> totalDistance * clampedThreshold },
            animationSpec = snapSpec,
        )

        this
            .onSizeChanged { size ->
                containerWidthPx = size.width.toFloat()
            }
            .anchoredDraggable(
                state = state.anchoredState,
                orientation = Orientation.Horizontal,
                enabled = true,
                flingBehavior = flingBehavior,
            )
            .graphicsLayer {
                val offset = state.offsetPx
                val frac = abs(state.dragFraction(travelPx))
                translationX = offset
                val scale = if (prefersReducedMotion) 1f else (1f - frac * 0.035f).coerceIn(0.95f, 1f)
                scaleX = scale
                scaleY = scale
                alpha = (1f - frac * 0.28f).coerceIn(0.65f, 1f)
            }
    }
}

/**
 * Animated circular editorial dial arc that sweeps smoothly to `score / 100f` with calibrated
 * weighted spring physics while staying crisp at rest.
 */
@Composable
fun AtelierMatchScoreGauge(
    scoreFraction: Float,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    strokeWidth: Dp = 2.5.dp,
    activeColor: Color = FitFolioThemeTokens.semantic.bronzeAccent,
    trackColor: Color = activeColor.copy(alpha = 0.22f),
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val clamped = scoreFraction.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = FitFolioMotion.WeightedSpring.dampingRatio,
                stiffness = FitFolioMotion.WeightedSpring.stiffness,
            )
        },
        label = "matchScoreGaugeSweep",
    )

    Canvas(modifier = modifier.size(size)) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(
            width = (this.size.width - strokePx).coerceAtLeast(1f),
            height = (this.size.height - strokePx).coerceAtLeast(1f),
        )
        drawArc(
            color = trackColor,
            startAngle = -225f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
        if (animatedProgress > 0.005f) {
            drawArc(
                color = activeColor,
                startAngle = -225f,
                sweepAngle = 270f * animatedProgress,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * Shared expressive Material 3 `ButtonGroup` rating bar for outfit feedback across Morning Feed
 * and Mannequin Studio. Animates sibling widths smoothly via `Modifier.animateWidth`, morphs
 * segment corner radii from crisp rest corners to pressed/pill radii, and fires differentiated
 * haptics per rating level (`Reject`, `SegmentTick`, `ToggleOn`, `Confirm`).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AtelierExpressiveRatingBar(
    selectedRating: OutfitRatingLevel?,
    onRate: (OutfitRatingLevel) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showTasteSavedCaption: Boolean = true,
    pillHeight: Dp = 36.dp,
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val context = LocalContext.current
    val view = LocalView.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ButtonGroup(
            overflowIndicator = {},
            modifier = Modifier.fillMaxWidth(),
            expandedRatio = ButtonGroupDefaults.ExpandedRatio,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutfitRatingLevel.entries.forEach { level ->
                customItem(
                    buttonGroupContent = {
                        val isSelected = selectedRating == level
                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()
                        val selectionBounce = remember { Animatable(1f) }

                        LaunchedEffect(isSelected, prefersReducedMotion) {
                            if (isSelected && !prefersReducedMotion) {
                                selectionBounce.snapTo(1.045f)
                                selectionBounce.animateTo(1f, FitFolioMotion.ExpressiveSpring)
                            } else {
                                selectionBounce.snapTo(1f)
                            }
                        }

                        val targetCorner = when {
                            isSelected -> 18.dp
                            isPressed -> 12.dp
                            else -> 6.dp
                        }
                        val animatedCorner by animateDpAsState(
                            targetValue = targetCorner,
                            animationSpec = if (prefersReducedMotion) {
                                snap()
                            } else {
                                spring(
                                    dampingRatio = FitFolioMotion.TactileSpring.dampingRatio,
                                    stiffness = FitFolioMotion.TactileSpring.stiffness,
                                    visibilityThreshold = Dp.VisibilityThreshold,
                                )
                            },
                            label = "ratingPillCorner_${level.name}",
                        )
                        val shape = RoundedCornerShape(animatedCorner)

                        val targetContainer = when {
                            isSelected && level == OutfitRatingLevel.PASS ->
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f)
                            isSelected && level == OutfitRatingLevel.MEH ->
                                semantic.bronzeSoft
                            isSelected && level == OutfitRatingLevel.GOOD ->
                                semantic.scorePositiveContainer
                            isSelected && level == OutfitRatingLevel.LOVE ->
                                semantic.bronzeAccent
                            else -> semantic.cutoutStage.copy(alpha = 0.72f)
                        }
                        val targetContent = when {
                            isSelected && level == OutfitRatingLevel.PASS ->
                                MaterialTheme.colorScheme.onErrorContainer
                            isSelected && level == OutfitRatingLevel.MEH ->
                                MaterialTheme.colorScheme.onSurface
                            isSelected && level == OutfitRatingLevel.GOOD ->
                                semantic.scorePositiveContent
                            isSelected && level == OutfitRatingLevel.LOVE ->
                                semantic.onBronzeAccent
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val targetBorder = when {
                            isSelected && level == OutfitRatingLevel.PASS ->
                                MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                            isSelected && level == OutfitRatingLevel.MEH ->
                                semantic.bronzeAccent.copy(alpha = 0.55f)
                            isSelected && level == OutfitRatingLevel.GOOD ->
                                semantic.scorePositiveContent.copy(alpha = 0.45f)
                            isSelected && level == OutfitRatingLevel.LOVE ->
                                semantic.bronzeAccent
                            else -> semantic.cutoutBorder.copy(alpha = 0.65f)
                        }

                        val containerColor by animateColorAsState(
                            targetValue = targetContainer,
                            animationSpec = if (prefersReducedMotion) snap() else tween(160),
                            label = "ratingContainer_${level.name}",
                        )
                        val contentColor by animateColorAsState(
                            targetValue = targetContent,
                            animationSpec = if (prefersReducedMotion) snap() else tween(160),
                            label = "ratingContent_${level.name}",
                        )
                        val borderColor by animateColorAsState(
                            targetValue = targetBorder,
                            animationSpec = if (prefersReducedMotion) snap() else tween(160),
                            label = "ratingBorder_${level.name}",
                        )

                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .animateWidth(interactionSource)
                                .height(pillHeight)
                                .graphicsLayer {
                                    scaleX = selectionBounce.value
                                    scaleY = selectionBounce.value
                                }
                                .clip(shape)
                                .selectable(
                                    selected = isSelected,
                                    enabled = enabled,
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.RadioButton,
                                    onClick = {
                                        when (level) {
                                            OutfitRatingLevel.PASS -> AtelierHaptics.reject(view)
                                            OutfitRatingLevel.MEH -> AtelierHaptics.segmentTick(view)
                                            OutfitRatingLevel.GOOD -> AtelierHaptics.toggle(view, checked = true)
                                            OutfitRatingLevel.LOVE -> AtelierHaptics.playFavoriteBloomSymphony(context, view)
                                        }
                                        onRate(level)
                                    },
                                ),
                            shape = shape,
                            color = containerColor,
                            contentColor = contentColor,
                            border = BorderStroke(
                                width = if (isSelected) 1.2.dp else 0.75.dp,
                                color = borderColor,
                            ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = level.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = contentColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    menuContent = {},
                )
            }
        }

        AnimatedVisibility(
            visible = showTasteSavedCaption && selectedRating != null,
            enter = if (prefersReducedMotion) {
                EnterTransition.None
            } else {
                fadeIn(tween(180)) + expandVertically(tween(200, easing = FitFolioMotion.EditorialEase))
            },
            exit = if (prefersReducedMotion) {
                ExitTransition.None
            } else {
                fadeOut(tween(120)) + shrinkVertically(tween(140))
            },
        ) {
            Text(
                text = "Saved to personal taste",
                style = MaterialTheme.typography.labelSmall,
                color = semantic.bronzeAccent,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
    }
}

/**
 * Vector checkmark drawn continuously via Android `PathMeasure.getSegment` with spring overshoot,
 * giving irreversible actions ("Wore This" -> "Logged", Packing checks) physical stroke feedback.
 */
@Composable
fun AtelierAnimatedCheckmark(
    checked: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 2.dp,
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val progress = remember { Animatable(if (checked && prefersReducedMotion) 1f else 0f) }
    LaunchedEffect(checked, prefersReducedMotion) {
        if (!checked) {
            progress.snapTo(0f)
        } else if (prefersReducedMotion) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.68f,
                    stiffness = 460f,
                ),
            )
        }
    }

    val measure = remember { android.graphics.PathMeasure() }
    val androidPath = remember { android.graphics.Path() }
    val segmentPath = remember { android.graphics.Path() }

    Canvas(modifier = modifier) {
        val t = progress.value.coerceIn(0f, 1f)
        if (t <= 0f) return@Canvas
        androidPath.reset()
        androidPath.moveTo(size.width * 0.18f, size.height * 0.54f)
        androidPath.lineTo(size.width * 0.42f, size.height * 0.78f)
        androidPath.lineTo(size.width * 0.84f, size.height * 0.24f)

        measure.setPath(androidPath, false)
        val totalLen = measure.length
        segmentPath.reset()
        measure.getSegment(0f, totalLen * t, segmentPath, true)

        drawPath(
            path = segmentPath.asComposePath(),
            color = color,
            style = Stroke(
                width = strokeWidth.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

private data class MicroBurstParticle(
    val angleRad: Float,
    val speedFactor: Float,
    val radiusDp: Float,
    val colorIndex: Int,
)

private val MICRO_BURST_PARTICLES = List(14) { index ->
    val angle = (index.toFloat() / 14f) * (2f * Math.PI.toFloat()) + (index % 3) * 0.14f
    val speed = 0.62f + ((index * 37) % 10) / 18f
    val radius = 1.6f + (index % 3) * 0.75f
    MicroBurstParticle(
        angleRad = angle,
        speedFactor = speed,
        radiusDp = radius,
        colorIndex = index,
    )
}

/**
 * Draw-phase particle burst that blooms outward with soft downward gravity decay whenever
 * [triggerKey] increments above zero, costing zero layout passes.
 */
@Composable
fun AtelierMicroBurst(
    triggerKey: Int,
    modifier: Modifier = Modifier,
    palette: List<Color> = emptyList(),
) {
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val semantic = FitFolioThemeTokens.semantic
    val resolvedPalette = remember(palette, semantic) {
        if (palette.isNotEmpty()) {
            palette
        } else {
            listOf(semantic.bronzeAccent, semantic.bronzeSoft, semantic.scorePositiveContainer)
        }
    }
    val progress = remember { Animatable(1f) }
    var lastTrigger by remember { mutableIntStateOf(triggerKey) }

    LaunchedEffect(triggerKey, prefersReducedMotion) {
        if (triggerKey <= 0 || triggerKey == lastTrigger) {
            lastTrigger = triggerKey
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        lastTrigger = triggerKey
        if (prefersReducedMotion) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 540, easing = FitFolioMotion.EditorialEase),
            )
        }
    }

    Canvas(modifier = modifier) {
        val t = progress.value
        if (t <= 0f || t >= 0.999f) return@Canvas
        val maxReachPx = size.minDimension.coerceAtLeast(36.dp.toPx()) * 0.68f
        val alpha = (1f - t * t).coerceIn(0f, 1f)
        val gravityPx = 12.dp.toPx() * (t * t)

        MICRO_BURST_PARTICLES.forEach { particle ->
            val reach = maxReachPx * particle.speedFactor * t
            val px = center.x + cos(particle.angleRad) * reach
            val py = center.y + sin(particle.angleRad) * reach + gravityPx
            val color = resolvedPalette[particle.colorIndex % resolvedPalette.size]
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = (particle.radiusDp * (1f - t * 0.45f)).dp.toPx(),
                center = Offset(px, py),
            )
        }
    }
}

/**
 * Subtle draw-phase diagonal specular gleam across fresh status pills (for example "Untried Match"
 * or "Planned for Today"), automatically disabled when reduced motion is active.
 */
fun Modifier.editorialShimmerSweep(
    enabled: Boolean = true,
    shimmerColor: Color = Color.White,
): Modifier = if (!enabled) {
    this
} else {
    composed {
        val prefersReducedMotion = rememberPrefersReducedMotion()
        if (prefersReducedMotion) {
            this
        } else {
            val infinite = rememberInfiniteTransition(label = "editorialShimmerSweep")
            val sweepFraction by infinite.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.45f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 2800, delayMillis = 900, easing = FitFolioMotion.SilkDrapeEase),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "shimmerFraction",
            )
            this.drawWithContent {
                drawContent()
                val w = size.width
                val h = size.height
                if (w > 0f && h > 0f) {
                    val bandWidth = w * 0.36f
                    val startX = (sweepFraction * w) - bandWidth * 0.5f
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                shimmerColor.copy(alpha = 0.24f),
                                Color.Transparent,
                            ),
                            start = Offset(startX, 0f),
                            end = Offset(startX + bandWidth, h),
                        ),
                        size = size,
                    )
                }
            }
        }
    }
}
