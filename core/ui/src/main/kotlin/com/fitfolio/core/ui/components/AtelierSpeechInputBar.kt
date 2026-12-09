package com.fitfolio.core.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion

/**
 * Reusable zero-slop architectural speech input bar (`4.dp` bounds, `1.dp` hairline border,
 * `0.dp` shadow) showing live partial/final transcript and pulsing border strictly while listening.
 */
@Composable
fun AtelierSpeechInputBar(
    status: AtelierSpeechStatus,
    isAvailable: Boolean,
    onToggleListening: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Tap Dictate to speak a label or note",
    applyLabel: String = "Apply",
    onApplyTranscript: ((String) -> Unit)? = null,
    onClearTranscript: (() -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()

    val listeningBorderAlpha: Float = if (status.isListening && !prefersReducedMotion) {
        val infinite = rememberInfiniteTransition(label = "atelierSpeechBarPulse")
        val animatedAlpha by infinite.animateFloat(
            initialValue = 0.45f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 720, easing = FitFolioMotion.EditorialEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "speechBarPulseAlpha",
        )
        animatedAlpha
    } else if (status.isListening) {
        1.0f
    } else {
        0.85f
    }

    val activeTranscript = status.finalTranscript?.trim()?.takeIf { it.isNotEmpty() }
        ?: status.partialTranscript.trim().takeIf { it.isNotEmpty() }
        ?: ""
    val hasError = !status.errorMessage.isNullOrBlank()
    val borderColor = when {
        hasError -> MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
        status.isListening -> semantic.bronzeAccent.copy(alpha = listeningBorderAlpha)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    val statusEyebrow = buildString {
        append(if (status.isListening) "LISTENING" else "VOICE NOTE")
        append(" · ")
        append(status.engine.displayLabel.uppercase())
    }

    Surface(
        shape = RoundedCornerShape(4.dp),
        color = semantic.studioCard,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("atelier_speech_input_bar"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = statusEyebrow,
                        style = FitFolioEditorialText.eyebrow,
                        color = if (status.isListening) {
                            semantic.bronzeAccent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            hasError -> status.errorMessage.orEmpty()
                            activeTranscript.isNotEmpty() -> activeTranscript
                            !isAvailable -> "On-device speech engine unavailable on this device"
                            else -> placeholder
                        },
                        style = if (activeTranscript.isNotEmpty()) {
                            MaterialTheme.typography.bodyMedium
                        } else {
                            MaterialTheme.typography.bodySmall
                        },
                        color = when {
                            hasError -> MaterialTheme.colorScheme.error
                            activeTranscript.isNotEmpty() -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("atelier_speech_transcript"),
                    )
                }

                AtelierSpeechMicButton(
                    isListening = status.isListening,
                    enabled = isAvailable && status.engine != AtelierSpeechEngineKind.UNAVAILABLE,
                    onClick = onToggleListening,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }

            if (activeTranscript.isNotEmpty() && (onApplyTranscript != null || onClearTranscript != null)) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onClearTranscript != null) {
                        TextButton(
                            onClick = onClearTranscript,
                            shape = RoundedCornerShape(4.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 34.dp)
                                .testTag("atelier_speech_clear_button"),
                        ) {
                            Text(
                                text = "Clear",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (onApplyTranscript != null) {
                        OutlinedButton(
                            onClick = { onApplyTranscript(activeTranscript) },
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.primary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .defaultMinSize(minHeight = 34.dp)
                                .testTag("atelier_speech_apply_button"),
                        ) {
                            Text(
                                text = applyLabel,
                                style = FitFolioEditorialText.tabularSpec,
                            )
                        }
                    }
                }
            }
        }
    }
}
