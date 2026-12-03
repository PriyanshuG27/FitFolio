package com.fitfolio.core.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.WarmthTier
import kotlinx.coroutines.launch

object FitFolioMotion {
    val ExpressiveSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 380f,
    )

    val TactileSpring = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 460f,
    )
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
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        val staggerDelay = (index.coerceIn(0, 5)) * 32
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 260,
                delayMillis = staggerDelay,
                easing = FastOutSlowInEasing,
            ),
        )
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
    val infinite = rememberInfiniteTransition(label = "atelierPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.76f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseScale",
    )
    val ringAlpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )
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
