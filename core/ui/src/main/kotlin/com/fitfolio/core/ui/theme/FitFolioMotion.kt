package com.fitfolio.core.ui.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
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
import com.fitfolio.core.model.WarmthTier
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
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

/**
 * Deterministic hero transition key helper for garment cutouts across screens.
 */
fun atelierGarmentSharedKey(garmentId: String, prefix: String? = null): String =
    if (prefix.isNullOrBlank()) "garment_$garmentId" else "${prefix}_garment_$garmentId"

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
 * Subtle 3D perspective tilt + tactile compression on touch using non-consuming
 * [PointerEventPass.Initial] inspection so child taps and nested scrolls remain untouched.
 */
fun Modifier.perspectiveTiltCard(
    enabled: Boolean = true,
    maxTiltDeg: Float = 3f,
    pressedScale: Float = 0.985f,
): Modifier = if (!enabled) {
    this
} else {
    composed {
        val prefersReducedMotion = rememberPrefersReducedMotion()
        if (prefersReducedMotion) {
            this
        } else {
            val rotX = remember { Animatable(0f) }
            val rotY = remember { Animatable(0f) }
            val scale = remember { Animatable(1f) }
            val scope = rememberCoroutineScope()
            val latestMaxTilt by rememberUpdatedState(maxTiltDeg.coerceIn(0f, 12f))
            val latestPressedScale by rememberUpdatedState(pressedScale.coerceIn(0.85f, 1f))
            var activeGestureJob by remember { mutableStateOf<Job?>(null) }

            LaunchedEffect(enabled) {
                if (!enabled) {
                    activeGestureJob?.cancel()
                    launch { rotX.snapTo(0f) }
                    launch { rotY.snapTo(0f) }
                    launch { scale.snapTo(1f) }
                }
            }

            this
                .graphicsLayer {
                    rotationX = rotX.value
                    rotationY = rotY.value
                    cameraDistance = 14f * density
                    val s = scale.value
                    scaleX = s
                    scaleY = s
                }
                .pointerInput(enabled) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        val halfW = (size.width * 0.5f).coerceAtLeast(1f)
                        val halfH = (size.height * 0.5f).coerceAtLeast(1f)

                        fun animateTiltToward(pos: Offset) {
                            val nx = ((pos.x - halfW) / halfW).coerceIn(-1f, 1f)
                            val ny = ((pos.y - halfH) / halfH).coerceIn(-1f, 1f)
                            val targetX = -ny * latestMaxTilt
                            val targetY = nx * latestMaxTilt
                            activeGestureJob?.cancel()
                            activeGestureJob = scope.launch {
                                if (abs(targetX - rotX.targetValue) > 0.05f) {
                                    launch { rotX.animateTo(targetX, FitFolioMotion.TactileSpring) }
                                }
                                if (abs(targetY - rotY.targetValue) > 0.05f) {
                                    launch { rotY.animateTo(targetY, FitFolioMotion.TactileSpring) }
                                }
                                if (abs(latestPressedScale - scale.targetValue) > 0.001f) {
                                    launch { scale.animateTo(latestPressedScale, FitFolioMotion.TactileSpring) }
                                }
                            }
                        }

                        try {
                            animateTiltToward(down.position)
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pointer = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (pointer == null || !pointer.pressed) {
                                    break
                                }
                                animateTiltToward(pointer.position)
                            }
                        } finally {
                            activeGestureJob?.cancel()
                            activeGestureJob = scope.launch {
                                launch { rotX.animateTo(0f, FitFolioMotion.TactileSpring) }
                                launch { rotY.animateTo(0f, FitFolioMotion.TactileSpring) }
                                launch { scale.animateTo(1f, FitFolioMotion.TactileSpring) }
                            }
                        }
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
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        scope.launch {
                            scale.animateTo(latestPressedScale, FitFolioMotion.TactileSpring)
                        }
                        waitForUpOrCancellation(pass = PointerEventPass.Initial)
                        scope.launch {
                            scale.animateTo(1f, FitFolioMotion.TactileSpring)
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
    index: Int = 0,
    modifier: Modifier = Modifier,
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
        CircularProgressIndicator(
            modifier = Modifier.size(size * 0.44f),
            strokeWidth = 2.5.dp,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * Luxury editorial skeleton shimmer surface powered by [rememberInfiniteTransition]
 * GPU gradient sweep. Safe under Compose UI test clocks.
 */
@Composable
fun AtelierShimmerSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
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
            .border(1.dp, borderColor, shape)
            .drawBehind {
                drawRect(color = baseColor)
                val bandWidth = (size.width * 0.55f).coerceAtLeast(1f)
                val centerX = size.width * sweepProgress
                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        highlightColor.copy(alpha = 0.65f),
                        bronzeTint.copy(alpha = 0.14f),
                        highlightColor.copy(alpha = 0.65f),
                        Color.Transparent,
                    ),
                    start = Offset(centerX - bandWidth, 0f),
                    end = Offset(centerX + bandWidth, size.height),
                )
                drawRect(brush = sheenBrush)
            },
    )
}

/**
 * Viewfinder imaging overlay featuring subtle corner reticle ticks and a sweeping vertical
 * bronze laser line powered by [rememberInfiniteTransition].
 */
@Composable
fun AtelierScanVeil(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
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
            val tickStroke = 1.75.dp.toPx()
            val tickColor = accentColor.copy(alpha = 0.85f)

            // Soft edge framing wash
            drawRoundRect(
                color = accentColor.copy(alpha = 0.06f),
                cornerRadius = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )

            // Four subtle corner viewfinder L-ticks
            val corners = listOf(
                // Top-left
                Triple(Offset(inset, inset), Offset(inset + tickLen, inset), Offset(inset, inset + tickLen)),
                // Top-right
                Triple(Offset(w - inset, inset), Offset(w - inset - tickLen, inset), Offset(w - inset, inset + tickLen)),
                // Bottom-left
                Triple(Offset(inset, h - inset), Offset(inset + tickLen, h - inset), Offset(inset, h - inset - tickLen)),
                // Bottom-right
                Triple(Offset(w - inset, h - inset), Offset(w - inset - tickLen, h - inset), Offset(w - inset, h - inset - tickLen)),
            )
            for ((corner, horizEnd, vertEnd) in corners) {
                drawLine(
                    color = tickColor,
                    start = corner,
                    end = horizEnd,
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tickColor,
                    start = corner,
                    end = vertEnd,
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Round,
                )
            }

            // Sweeping vertical bronze imaging laser line + soft trailing halo
            val laserX = (w * scanPosition).coerceIn(inset, (w - inset).coerceAtLeast(inset))
            val washHalfWidth = (w * 0.14f).coerceAtLeast(18.dp.toPx())
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        accentColor.copy(alpha = 0.18f),
                        Color.Transparent,
                    ),
                    startX = (laserX - washHalfWidth).coerceAtLeast(0f),
                    endX = (laserX + washHalfWidth).coerceAtMost(w),
                ),
                topLeft = Offset((laserX - washHalfWidth).coerceAtLeast(0f), inset),
                size = Size(
                    width = ((laserX + washHalfWidth).coerceAtMost(w) - (laserX - washHalfWidth).coerceAtLeast(0f)).coerceAtLeast(0f),
                    height = (h - inset * 2f).coerceAtLeast(0f),
                ),
            )
            drawLine(
                color = accentColor.copy(alpha = 0.92f),
                start = Offset(laserX, inset),
                end = Offset(laserX, (h - inset).coerceAtLeast(inset)),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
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
    suffix: String = "",
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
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
 * Tactile segmented switch whose active pill physically glides horizontally across segments
 * with [FitFolioMotion.MagneticSpring] physics and subtle [HapticFeedbackType.TextHandleMove].
 */
@Composable
fun AtelierSlidingSegmentedPill(
    options: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    optionTestTag: ((Int) -> String)? = null,
    darkPill: Boolean = true,
) {
    if (options.isEmpty()) return
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val safeSelectedIndex = selectedIndex.coerceIn(0, options.lastIndex)

    val pillColor = if (darkPill) {
        MaterialTheme.colorScheme.primary
    } else {
        semantic.bronzeSoft
    }
    val pillBorderColor = if (darkPill) {
        Color.Transparent
    } else {
        semantic.bronzeAccent.copy(alpha = 0.45f)
    }
    val activeTextColor = if (darkPill) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    val inactiveTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    val tabBounds = remember(options.size) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    var initialized by remember(options.size) { mutableStateOf(false) }
    var lastAnimatedIndex by remember(options.size) { mutableStateOf(safeSelectedIndex) }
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
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        BoxWithConstraints(
            modifier = Modifier.padding(3.dp),
        ) {
            val stretchTabs = constraints.hasFixedWidth
            val activeX = if (initialized) animX.value else (targetBounds?.first ?: 0f)
            val activeW = if (initialized) animW.value else (targetBounds?.second ?: 0f)

            Box(modifier = Modifier.matchParentSize()) {
                if (activeW > 0f) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(activeX.roundToInt(), 0) }
                            .width(with(density) { activeW.toDp() })
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(pillColor)
                            .then(
                                if (pillBorderColor != Color.Transparent) {
                                    Modifier.border(1.dp, pillBorderColor, CircleShape)
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            }

            Row(
                modifier = if (stretchTabs) Modifier.fillMaxWidth() else Modifier,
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
                        label = "segmentedPillText_$index",
                    )
                    val tagModifier = optionTestTag?.invoke(index)?.let { Modifier.testTag(it) } ?: Modifier
                    Box(
                        modifier = (if (stretchTabs) Modifier.weight(1f) else Modifier)
                            .defaultMinSize(minHeight = 30.dp)
                            .clip(CircleShape)
                            .then(tagModifier)
                            .onPlaced { coords ->
                                tabBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                            }
                            .selectable(
                                selected = isSelected,
                                role = Role.Tab,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectIndex(index)
                                },
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Design Spells favorite toggle button with spring overshoot scale (`1f -> 1.28f -> 1f`),
 * expanding fading bronze halo ring, and [HapticFeedbackType.LongPress] feedback on favorite.
 */
@Composable
fun AtelierHeartBurstButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 34.dp,
    favoriteContentDescription: String = "Remove from favorites",
    unfavoriteContentDescription: String = "Save to favorites",
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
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
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = if (prefersReducedMotion) snap() else tween(180, easing = FitFolioMotion.EditorialEase),
        label = "heartBurstBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFavorite) {
            semantic.bronzeAccent.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = if (prefersReducedMotion) snap() else tween(180, easing = FitFolioMotion.EditorialEase),
        label = "heartBurstBorder",
    )

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        val ring = ringProgress.value
        if (ring in 0.01f..0.99f) {
            val bronzeColor = semantic.bronzeAccent
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseRadius = this.size.minDimension * 0.5f
                val maxRadius = baseRadius * 1.48f
                val currentRadius = baseRadius * 0.72f + (maxRadius - baseRadius * 0.72f) * ring
                val alpha = ((1f - ring) * 0.65f).coerceIn(0f, 1f)
                drawCircle(
                    color = bronzeColor.copy(alpha = alpha),
                    radius = currentRadius,
                    style = Stroke(width = ((1f - ring) * 2.2f + 0.6f).dp.toPx()),
                )
            }
        }

        Surface(
            onClick = {
                haptics.performHapticFeedback(
                    if (!isFavorite) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
                )
                onToggle()
            },
            enabled = enabled,
            shape = CircleShape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            modifier = modifier
                .size(size)
                .semantics { selected = isFavorite }
                .pressableScale(enabled = enabled, pressedScale = 0.90f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isFavorite) {
                        Icons.Rounded.Favorite
                    } else {
                        Icons.Rounded.FavoriteBorder
                    },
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
                        .size(size * 0.5f)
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
 * Elastic lookbook pager indicator whose active obsidian/bronze pill stretches and glides
 * continuously across indicator dots driven by [currentPage] and [currentPageOffsetFraction].
 */
@Composable
fun AtelierElasticPagerIndicator(
    pageCount: Int,
    currentPage: Int,
    currentPageOffsetFraction: Float,
    modifier: Modifier = Modifier,
    maxDots: Int = 8,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
    dotSize: Dp = 6.dp,
    activeWidth: Dp = 20.dp,
    dotSpacing: Dp = 10.dp,
) {
    if (pageCount <= 1) return
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val visibleDots = pageCount.coerceAtMost(maxDots.coerceAtLeast(1))
    val safePage = currentPage.coerceIn(0, pageCount - 1)
    val effectiveOffset = if (prefersReducedMotion) 0f else currentPageOffsetFraction

    val rawPos = (safePage + effectiveOffset).coerceIn(0f, (pageCount - 1).toFloat())
    val mappedPos = if (pageCount <= visibleDots || pageCount <= 1) {
        rawPos.coerceIn(0f, (visibleDots - 1).toFloat())
    } else {
        (rawPos / (pageCount - 1).toFloat()) * (visibleDots - 1).toFloat()
    }

    val stepDp = (activeWidth * 0.5f) + dotSpacing
    val totalWidth = if (visibleDots == 1) {
        activeWidth
    } else {
        activeWidth + stepDp * (visibleDots - 1)
    }
    val bronzeAccent = FitFolioThemeTokens.semantic.bronzeAccent

    Box(
        modifier = modifier
            .semantics {
                contentDescription = "Page ${safePage + 1} of $pageCount"
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .width(totalWidth)
                .height(dotSize),
        ) {
            val dotPx = dotSize.toPx()
            val dotRadius = dotPx * 0.5f
            val activeWidthPx = activeWidth.toPx()
            val stepPx = stepDp.toPx()
            val centerY = size.height * 0.5f

            // Inactive indicator track dots
            for (i in 0 until visibleDots) {
                val cx = activeWidthPx * 0.5f + i * stepPx
                drawCircle(
                    color = inactiveColor,
                    radius = dotRadius,
                    center = Offset(cx, centerY),
                )
            }

            // Elastic stretching active pill bridging floor(mappedPos) -> ceil(mappedPos)
            val baseIdx = floor(mappedPos).toInt().coerceIn(0, visibleDots - 1)
            val nextIdx = min(baseIdx + 1, visibleDots - 1)
            val frac = (mappedPos - baseIdx).coerceIn(0f, 1f)

            val startCenter = activeWidthPx * 0.5f + baseIdx * stepPx
            val endCenter = activeWidthPx * 0.5f + nextIdx * stepPx

            val stretchT = if (frac <= 0.5f) frac * 2f else 1f
            val catchupT = if (frac <= 0.5f) 0f else (frac - 0.5f) * 2f

            val pillLeft = (startCenter + (endCenter - startCenter) * catchupT) - activeWidthPx * 0.5f
            val pillRight = (startCenter + (endCenter - startCenter) * stretchT) + activeWidthPx * 0.5f
            val pillWidth = (pillRight - pillLeft).coerceAtLeast(dotPx)

            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(activeColor, bronzeAccent),
                    startX = pillLeft,
                    endX = pillLeft + pillWidth,
                ),
                topLeft = Offset(pillLeft, 0f),
                size = Size(pillWidth, dotPx),
                cornerRadius = CornerRadius(dotRadius, dotRadius),
            )
        }
    }
}

/**
 * Curated editorial lookbook archetype naming & styling note derived deterministically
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

        return when {
            lane == OccasionLane.GYM || hasAthletic -> LookArchetype(
                title = "Studio Motion",
                subtitle = "Technical proportions calibrated for movement and recovery.",
            )
            allDark && maxFormality >= 3 -> LookArchetype(
                title = "Noir Tailoring",
                subtitle = "Tonal charcoal and obsidian depth with crisp structural lines.",
            )
            allNeutral && maxFormality >= 3 -> LookArchetype(
                title = "Quiet Luxury",
                subtitle = buildNeutralSummary(outfit),
            )
            lane == OccasionLane.DATE || maxFormality >= 4 -> LookArchetype(
                title = "Evening Edit",
                subtitle = "Elevated silhouette balance paired with a polished finish.",
            )
            layer != null && layer.warmth.rank >= WarmthTier.MID.rank -> LookArchetype(
                title = "Layered Atelier",
                subtitle = "Structured ${layer.subCategory.lowercase()} anchoring a tonal core.",
            )
            hasDenim -> LookArchetype(
                title = "Off-Duty Archive",
                subtitle = "Relaxed denim texture balanced against clean everyday staples.",
            )
            allNeutral -> LookArchetype(
                title = "Clean Minimal",
                subtitle = "Airy neutral contrast built for effortless daily rotation.",
            )
            else -> {
                val focalPiece = outfit.onePiece ?: outfit.top ?: outfit.layer ?: outfit.footwear
                val toneName = focalPiece.primaryColor.name.lowercase().replace('_', ' ')
                LookArchetype(
                    title = "Focal Accent",
                    subtitle = if (outfit.isOnePiece) {
                        "Single-piece silhouette framing expressive $toneName tone."
                    } else {
                        "Grounded base framing expressive $toneName tone."
                    },
                )
            }
        }
    }

    private fun buildNeutralSummary(outfit: OutfitCandidate): String {
        val layerText = outfit.layer?.let { "topped with ${it.name.lowercase()}." }
            ?: "anchored by ${outfit.footwear.name.lowercase()}."
        return "A restrained neutral palette with refined drape, $layerText"
    }
}
