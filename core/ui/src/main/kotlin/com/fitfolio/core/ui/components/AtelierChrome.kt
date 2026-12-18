package com.fitfolio.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.core.ui.theme.withScrollInterpolatedWeight

/**
 * Editorial header with tracked bronze eyebrow, Instrument Serif display headline,
 * crisp architectural back button (for sub-screens), right-aligned action cluster,
 * and a `1.dp` hairline divider rule.
 */
@Composable
fun AtelierTopHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    onBackClick: (() -> Unit)? = null,
    backEnabled: Boolean = true,
    headlineScrollFraction: Float? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val headlineStyle = if (headlineScrollFraction != null) {
        MaterialTheme.typography.headlineLarge.withScrollInterpolatedWeight(headlineScrollFraction)
    } else {
        MaterialTheme.typography.headlineLarge
    }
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

    val hasTopMetaRow = onBackClick != null || !eyebrow.isNullOrBlank()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 6.dp)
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
                            onClick = {
                                AtelierHaptics.segmentTick(view)
                                onBackClick()
                            },
                            enabled = backEnabled,
                            shape = CircleShape,
                            color = semantic.studioCard,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                            shadowElevation = 1.dp,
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
                style = headlineStyle,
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
                        style = headlineStyle,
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
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = reveal.value
                    transformOrigin = TransformOrigin(0f, 0.5f)
                },
        )
    }
}

/**
 * Elevated warm ivory / obsidian studio card surface with delicate hairline perimeter
 * and soft gallery elevation so content blocks read cleanly above the linen canvas.
 */
@Composable
fun AtelierStudioCard(
    modifier: Modifier = Modifier,
    containerColor: Color = FitFolioThemeTokens.semantic.studioCard,
    cornerRadius: Dp = 22.dp,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
    shadowElevation: Dp = 1.5.dp,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardShape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = cardShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = shadowElevation,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

/**
 * Tactile elevated surface section rendered as an inviting rounded studio card (`20.dp`, `#FDFBF8`)
 * rather than flat full-bleed rules, keeping existing call sites lifted and cohesive.
 */
@Composable
fun EditorialSection(
    modifier: Modifier = Modifier,
    containerColor: Color = FitFolioThemeTokens.semantic.studioCard,
    @Suppress("UNUSED_PARAMETER") showTopDivider: Boolean = false,
    @Suppress("UNUSED_PARAMETER") showBottomDivider: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val resolvedContainer = if (containerColor == MaterialTheme.colorScheme.background) {
        FitFolioThemeTokens.semantic.studioCard
    } else {
        containerColor
    }
    AtelierStudioCard(
        modifier = modifier,
        containerColor = resolvedContainer,
        cornerRadius = 20.dp,
        shadowElevation = 1.5.dp,
        contentPadding = contentPadding,
        onClick = onClick,
        content = content,
    )
}

/**
 * Key-value Swiss care/spec ledger row with tabular numerals (`tnum`) and a `1.dp` hairline rule.
 */
@Composable
fun EditorialLedgerRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    showBottomDivider: Boolean = true,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label.uppercase(),
                style = FitFolioEditorialText.eyebrow,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = value,
                style = FitFolioEditorialText.tabularSpec,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (showBottomDivider) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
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
                .padding(horizontal = 20.dp, vertical = 6.dp),
            shape = RoundedCornerShape(14.dp),
            color = bg,
            shadowElevation = 1.dp,
            border = BorderStroke(
                1.dp,
                if (isError) MaterialTheme.colorScheme.error.copy(alpha = 0.25f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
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
                        painter = painterResource(R.drawable.ic_fitfolio_close),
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
 * Flat editorial empty-state band over `#F7F3EE` / `#171412` with `1.dp` hairline dividers,
 * static architectural icon frame, Instrument Serif headline, and `4.dp` CTA actions.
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

    AtelierStudioCard(
        modifier = modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        containerColor = semantic.studioCard,
        cornerRadius = 24.dp,
        shadowElevation = 2.dp,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.Start,
        ) {
            if (iconRes != null) {
                Surface(
                    shape = CircleShape,
                    color = semantic.cutoutStage,
                    border = BorderStroke(1.dp, semantic.cutoutBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            tint = semantic.bronzeAccent,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
            Text(
                text = eyebrow.uppercase(),
                style = FitFolioEditorialText.eyebrow,
                color = semantic.bronzeAccent,
                textAlign = TextAlign.Start,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Start,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start,
            )
            Spacer(modifier = Modifier.height(22.dp))
            Button(
                onClick = onPrimaryClick,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 13.dp),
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
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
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
