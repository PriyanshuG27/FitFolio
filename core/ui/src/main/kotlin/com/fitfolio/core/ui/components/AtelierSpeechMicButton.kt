package com.fitfolio.core.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion

/**
 * UI-level speech capture backend classification mirroring `SpeechCaptureEngineKind` without
 * coupling `:core:ui` to `:core:ml`.
 */
enum class AtelierSpeechEngineKind(val displayLabel: String) {
    GENAI_AICORE("AICore Speech"),
    MOONSHINE_TINY("Moonshine Offline"),
    UNAVAILABLE("Voice Unavailable"),
}

/**
 * UI-level live speech capture state consumed by [AtelierSpeechMicButton] and [AtelierSpeechInputBar].
 */
data class AtelierSpeechStatus(
    val engine: AtelierSpeechEngineKind = AtelierSpeechEngineKind.UNAVAILABLE,
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val finalTranscript: String? = null,
    val errorMessage: String? = null,
)

/**
 * Architectural `4.dp` speech trigger button with a `1.dp` hairline border, crisp vector stroke
 * mic icon, and subtle pulsing border strictly while [isListening] is true.
 */
@Composable
fun AtelierSpeechMicButton(
    isListening: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    idleLabel: String = "Dictate",
    listeningLabel: String = "Stop",
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val view = LocalView.current

    val pulseAlpha: Float = if (isListening && !prefersReducedMotion) {
        val infinite = rememberInfiniteTransition(label = "atelierSpeechMicPulse")
        val animatedAlpha by infinite.animateFloat(
            initialValue = 0.45f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 720, easing = FitFolioMotion.EditorialEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "micPulseAlpha",
        )
        animatedAlpha
    } else if (isListening) {
        1.0f
    } else {
        0.75f
    }

    val containerColor: Color = if (isListening) {
        semantic.bronzeSoft
    } else {
        semantic.studioCard
    }
    val borderColor: Color = if (isListening) {
        semantic.bronzeAccent.copy(alpha = pulseAlpha)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (enabled) 0.9f else 0.45f)
    }
    val contentColor: Color = if (!enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    } else if (isListening) {
        semantic.bronzeAccent
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = {
            AtelierHaptics.segmentTick(view)
            onClick()
        },
        enabled = enabled,
        shape = RoundedCornerShape(4.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .semantics { selected = isListening }
            .pressableScale(enabled = enabled, pressedScale = 0.96f)
            .testTag("atelier_speech_mic_button"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_fitfolio_mic),
                contentDescription = if (isListening) "Stop voice input" else "Start voice input",
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (isListening) listeningLabel else idleLabel,
                style = FitFolioEditorialText.tabularSpec,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}
