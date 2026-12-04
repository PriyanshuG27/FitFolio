package com.fitfolio.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion

/**
 * Editorial header with tracked bronze eyebrow, Instrument Serif display headline,
 * crisp circular back pill (for sub-screens), right-aligned action cluster, and a subtle
 * hairline bronze-to-outline editorial rule.
 */
@Composable
fun AtelierTopHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    onBackClick: (() -> Unit)? = null,
    backEnabled: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val reveal = remember { Animatable(if (prefersReducedMotion) 1f else 0f) }
    LaunchedEffect(prefersReducedMotion) {
        if (prefersReducedMotion) {
            reveal.snapTo(1f)
        } else {
            reveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 260, easing = FitFolioMotion.EditorialEase),
            )
        }
    }
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val ruleBrush = remember(semantic.bronzeAccent, outlineVariant) {
        Brush.horizontalGradient(
            colors = listOf(
                semantic.bronzeAccent.copy(alpha = 0.55f),
                outlineVariant.copy(alpha = 0.65f),
                Color.Transparent,
            ),
        )
    }

    val hasTopMetaRow = onBackClick != null || !eyebrow.isNullOrBlank()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 6.dp)
            .graphicsLayer {
                alpha = 0.86f + (0.14f * reveal.value)
            },
        verticalArrangement = Arrangement.spacedBy(if (hasTopMetaRow) 4.dp else 2.dp),
    ) {
        if (hasTopMetaRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (onBackClick != null) {
                        Surface(
                            onClick = onBackClick,
                            enabled = backEnabled,
                            shape = CircleShape,
                            color = semantic.studioCard,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .size(44.dp)
                                .pressableScale(enabled = backEnabled, pressedScale = 0.92f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_fitfolio_back),
                                    contentDescription = "Back",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (!eyebrow.isNullOrBlank()) {
                        Text(
                            text = eyebrow.uppercase(),
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    content = actions,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    content = actions,
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .graphicsLayer {
                    scaleX = reveal.value
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .background(ruleBrush),
        )
    }
}

/**
 * Tactile editorial filter capsule that transitions smoothly between Obsidian (active)
 * and Warm Oat (inactive) with spring press physics.
 */
@Composable
fun AtelierPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(durationMillis = 180),
        label = "pillBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 180),
        label = "pillFg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(durationMillis = 180),
        label = "pillBorder",
    )

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .defaultMinSize(minHeight = 38.dp)
            .pressableScale(pressedScale = 0.95f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingIcon != null) {
                leadingIcon()
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Crisp warm-ivory editorial studio card with subtle hairline sand border.
 */
@Composable
fun AtelierStudioCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    containerColor: Color = FitFolioThemeTokens.semantic.studioCard,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    elevation: Dp = 1.dp,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier
                .fillMaxWidth()
                .pressableScale(pressedScale = 0.985f),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = elevation,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content,
            )
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = elevation,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content,
            )
        }
    }
}

/**
 * Editorial inline banner for status confirmations or gentle error feedback.
 */
@Composable
fun AtelierNoticeBanner(
    text: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    AnimatedVisibility(
        visible = !text.isNullOrBlank(),
        enter = fadeIn(tween(200)) + expandVertically(),
        exit = fadeOut(tween(150)) + shrinkVertically(),
    ) {
        val bg = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            FitFolioThemeTokens.semantic.bronzeSoft
        }
        val fg = if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        }
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            shape = RoundedCornerShape(16.dp),
            color = bg,
            border = BorderStroke(
                1.dp,
                if (isError) MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                else MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = text.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = fg,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss",
                        tint = fg,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * Editorial empty-state showcase inspired by luxury fashion lookbooks.
 */
@Composable
fun AtelierEmptyState(
    eyebrow: String,
    title: String,
    body: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    iconRes: Int? = null,
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val floatOffsetDp: Float
    val haloScale: Float
    val haloAlpha: Float
    if (prefersReducedMotion || iconRes == null) {
        floatOffsetDp = 0f
        haloScale = 1f
        haloAlpha = 0.24f
    } else {
        val infinite = rememberInfiniteTransition(label = "atelierEmptyStateEmblem")
        val animFloat by infinite.animateFloat(
            initialValue = -2f,
            targetValue = 2f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FitFolioMotion.SilkDrapeEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "emblemFloat",
        )
        val animHaloScale by infinite.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FitFolioMotion.SilkDrapeEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "emblemHaloScale",
        )
        val animHaloAlpha by infinite.animateFloat(
            initialValue = 0.36f,
            targetValue = 0.14f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FitFolioMotion.SilkDrapeEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "emblemHaloAlpha",
        )
        floatOffsetDp = animFloat
        haloScale = animHaloScale
        haloAlpha = animHaloAlpha
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AtelierStudioCard(
            shape = RoundedCornerShape(28.dp),
            containerColor = semantic.studioCard,
            borderColor = semantic.cutoutBorder,
            elevation = 2.dp,
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
            modifier = Modifier.drawWithContent {
                drawContent()
                val cornerInset = 14.dp.toPx()
                val cornerArm = 12.dp.toPx()
                val tickStroke = 1.25.dp.toPx()
                val tickColor = semantic.bronzeAccent.copy(alpha = 0.36f)
                val w = size.width
                val h = size.height
                // Top-left & bottom-right architectural corner depth ticks
                drawLine(
                    color = tickColor,
                    start = Offset(cornerInset, cornerInset),
                    end = Offset(cornerInset + cornerArm, cornerInset),
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tickColor,
                    start = Offset(cornerInset, cornerInset),
                    end = Offset(cornerInset, cornerInset + cornerArm),
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tickColor,
                    start = Offset(w - cornerInset, h - cornerInset),
                    end = Offset(w - cornerInset - cornerArm, h - cornerInset),
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tickColor,
                    start = Offset(w - cornerInset, h - cornerInset),
                    end = Offset(w - cornerInset, h - cornerInset - cornerArm),
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Round,
                )
            },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (iconRes != null) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .graphicsLayer {
                                translationY = floatOffsetDp.dp.toPx()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val baseRadius = this.size.minDimension * 0.43f
                            drawCircle(
                                color = semantic.bronzeAccent.copy(alpha = haloAlpha),
                                radius = baseRadius * haloScale,
                                style = Stroke(width = 1.4.dp.toPx()),
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            shadowElevation = 2.dp,
                            modifier = Modifier.size(64.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(iconRes),
                                    contentDescription = null,
                                    tint = semantic.bronzeAccent,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }
                Text(
                    text = eyebrow.uppercase(),
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(22.dp))
                Button(
                    onClick = onPrimaryClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 13.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .pressableScale(),
                ) {
                    Text(primaryLabel, style = MaterialTheme.typography.labelLarge)
                }
                if (!secondaryLabel.isNullOrBlank() && onSecondaryClick != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onSecondaryClick,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(),
                    ) {
                        Text(secondaryLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
