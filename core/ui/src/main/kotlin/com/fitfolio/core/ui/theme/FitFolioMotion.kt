package com.fitfolio.core.ui.theme

import android.content.Context
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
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
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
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
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.components.displayName
import kotlinx.coroutines.launch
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
    val haptics = LocalHapticFeedback.current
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
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                    val barW = (activeW - insetPx * 2f).coerceAtLeast(with(density) { 12.dp.toPx() })
                    val barX = activeX + (activeW - barW) / 2f
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .offset { IntOffset(barX.roundToInt(), 0) }
                            .width(with(density) { barW.toDp() })
                            .height(2.5.dp)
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

            if (activeW > 0f) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = semantic.studioCard,
                    shadowElevation = 1.5.dp,
                    modifier = Modifier
                        .zIndex(0f)
                        .offset { IntOffset(activeX.roundToInt(), 0) }
                        .width(with(density) { activeW.toDp() })
                        .height(36.dp),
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
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = (this.size.minDimension * 0.5f) + (6.dp.toPx() * ring)
                val alpha = ((1f - ring) * 0.65f).coerceIn(0f, 1f)
                drawCircle(
                    color = bronzeColor.copy(alpha = alpha),
                    radius = radius,
                    style = Stroke(width = ((1f - ring) * 2.0f + 0.6f).dp.toPx()),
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
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(3.dp)
                    .drawBehind {
                        drawRoundRect(
                            color = trackColor,
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                        drawRoundRect(
                            color = fillColor,
                            size = Size(size.width * progressFraction, size.height),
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
 * Platform-differentiated haptic feedback constants (`CONFIRM`, `REJECT`, `SEGMENT_TICK`)
 * with clean fallbacks for older Android APIs and headless tests.
 */
object AtelierHaptics {
    fun confirm(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(constant)
    }

    fun reject(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(constant)
    }

    fun segmentTick(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= 34) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(constant)
    }
}

/**
 * Low-pass rotation-vector parallax offset (`[-1f..1f]` normalized) strictly active while the
 * lifecycle is `STARTED` and automatically zeroed when reduced motion is preferred or on devices
 * without motion sensors.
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
        var smoothX = 0f
        var smoothY = 0f
        var registered = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                val pitch = orientationAngles[1]
                val roll = orientationAngles[2]
                val refPitch = baselinePitch ?: pitch.also { baselinePitch = it }
                val refRoll = baselineRoll ?: roll.also { baselineRoll = it }
                val targetX = ((roll - refRoll) * 2.4f).coerceIn(-1f, 1f)
                val targetY = ((pitch - refPitch) * 2.4f).coerceIn(-1f, 1f)
                val nextX = smoothX + (targetX - smoothX) * 0.14f
                val nextY = smoothY + (targetY - smoothY) * 0.14f
                if (abs(nextX - smoothX) > 0.002f || abs(nextY - smoothY) > 0.002f) {
                    smoothX = nextX
                    smoothY = nextY
                    parallaxState.value = Offset(nextX, nextY)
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
