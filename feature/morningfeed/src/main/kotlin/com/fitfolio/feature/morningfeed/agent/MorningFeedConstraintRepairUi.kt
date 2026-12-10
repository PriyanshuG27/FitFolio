package com.fitfolio.feature.morningfeed.agent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import kotlin.math.abs
import kotlin.math.roundToInt

private val ARCHITECTURAL_BUTTON_SHAPE = RoundedCornerShape(4.dp)

/**
 * Flush hairline 1-line compound constraint repair section (`1.dp` rules, `tnum` score deltas,
 * `4.dp` `[Apply in Studio]` and optional `[Save Rule]` actions; zero pills, zero sparkles,
 * zero chat bubbles). Shared cleanly by Morning Feed and Mannequin Studio.
 */
@Composable
internal fun ConstraintRepairPanel(
    query: String,
    isRepairing: Boolean,
    activePlan: ConstraintRepairPlan?,
    isRuleSaved: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmitRepair: () -> Unit,
    onApplyInStudio: () -> Unit,
    onDismissPlan: () -> Unit,
    modifier: Modifier = Modifier,
    anchorLabel: String? = null,
    onSaveRule: (() -> Unit)? = null,
    showLaundryCheckAction: Boolean = false,
    isCheckingLaundry: Boolean = false,
    onRunLaundryCheck: (() -> Unit)? = null,
    inputTestTag: String = "constraint_repair_input",
    submitTestTag: String = "constraint_repair_submit",
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current

    Surface(
        shape = RectangleShape,
        color = MaterialTheme.colorScheme.background,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("constraint_repair_section"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val eyebrowText = if (!anchorLabel.isNullOrBlank()) {
                        "CONSTRAINT REPAIR · ${anchorLabel.uppercase()}"
                    } else {
                        "CONSTRAINT REPAIR"
                    }
                    Text(
                        text = eyebrowText,
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (showLaundryCheckAction && onRunLaundryCheck != null) {
                        TextButton(
                            onClick = onRunLaundryCheck,
                            enabled = !isCheckingLaundry,
                            shape = ARCHITECTURAL_BUTTON_SHAPE,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 28.dp)
                                .testTag("unblock_closet_trigger"),
                        ) {
                            if (isCheckingLaundry) {
                                AtelierLoadingIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = semantic.bronzeAccent,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = "Unblock Closet",
                                style = FitFolioEditorialText.tabularSpec,
                                color = semantic.bronzeAccent,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = {
                            Text(
                                text = "Client pitch, humid, AC train, no sneakers...",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        singleLine = true,
                        shape = ARCHITECTURAL_BUTTON_SHAPE,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!isRepairing && query.isNotBlank()) {
                                    onSubmitRepair()
                                }
                            },
                        ),
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = {
                                        onQueryChange("")
                                        onDismissPlan()
                                    },
                                    modifier = Modifier.testTag("constraint_repair_clear_input"),
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_close),
                                        contentDescription = "Clear constraints",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(inputTestTag),
                    )

                    Button(
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onSubmitRepair()
                        },
                        enabled = !isRepairing && query.isNotBlank(),
                        shape = ARCHITECTURAL_BUTTON_SHAPE,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(submitTestTag),
                    ) {
                        if (isRepairing) {
                            AtelierLoadingIndicator(
                                modifier = Modifier
                                    .size(18.dp)
                                    .testTag("constraint_repair_loading"),
                                color = LocalContentColor.current,
                            )
                        } else {
                            Text(
                                text = "Repair",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        }
                    }
                }

                if (activePlan != null) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${activePlan.parsedLane.displayName.uppercase()} · REPAIR DIFF",
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        activePlan.proposal.scoreAfter?.let { after ->
                            Text(
                                text = "${after.roundToInt()} Match",
                                style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("constraint_repair_diff_list"),
                    ) {
                        activePlan.proposal.mutations.forEachIndexed { index, mutation ->
                            AgentDiffMutationRow(
                                mutation = mutation,
                                showBottomDivider = index < activePlan.proposal.mutations.lastIndex,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                AtelierHaptics.confirm(view)
                                onApplyInStudio()
                            },
                            enabled = activePlan.proposal.candidateOutfit != null,
                            shape = ARCHITECTURAL_BUTTON_SHAPE,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("constraint_repair_apply_button"),
                        ) {
                            Text(
                                text = "Apply in Studio",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        }

                        if (activePlan.suggestedRule != null && onSaveRule != null) {
                            if (isRuleSaved) {
                                Text(
                                    text = "Rule saved",
                                    style = FitFolioEditorialText.tabularSpec,
                                    color = semantic.scorePositiveContent,
                                    modifier = Modifier.testTag("constraint_repair_rule_saved_label"),
                                )
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        AtelierHaptics.confirm(view)
                                        onSaveRule()
                                    },
                                    shape = ARCHITECTURAL_BUTTON_SHAPE,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .testTag("constraint_repair_save_rule_button"),
                                ) {
                                    Text(
                                        text = "Save Rule",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        TextButton(
                            onClick = onDismissPlan,
                            shape = ARCHITECTURAL_BUTTON_SHAPE,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("constraint_repair_dismiss_button"),
                        ) {
                            Text(
                                text = "Dismiss",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/**
 * Single flush hairline diff row rendering slot mutation text and `tnum` score delta.
 */
@Composable
internal fun AgentDiffMutationRow(
    mutation: AgentDiffMutation,
    modifier: Modifier = Modifier,
    showBottomDivider: Boolean = true,
) {
    val semantic = FitFolioThemeTokens.semantic
    val headline = when {
        mutation.previousLabel != null && mutation.nextLabel != null ->
            "${mutation.actionLabel}: ${mutation.previousLabel} -> ${mutation.nextLabel}"
        mutation.nextLabel != null ->
            "${mutation.actionLabel}: ${mutation.nextLabel}"
        mutation.previousLabel != null ->
            "${mutation.actionLabel}: ${mutation.previousLabel}"
        else -> mutation.actionLabel
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (mutation.reason.isNotBlank()) {
                    Text(
                        text = mutation.reason,
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (mutation.scoreDelta != 0.0 || mutation.actionLabel == "Keep Current Look") {
                val deltaText = formatTabularScoreDelta(mutation.scoreDelta)
                val deltaColor = when {
                    mutation.scoreDelta > 0.0 -> semantic.scorePositiveContent
                    mutation.scoreDelta < 0.0 -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                    text = deltaText,
                    style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                    color = deltaColor,
                    maxLines = 1,
                )
            }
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
 * Flush hairline briefing strip for [AgentBriefingType.WEATHER_SHIFT_ALERT] and
 * [AgentBriefingType.LAUNDRY_UNBLOCK]. Mutates state only on explicit user button tap.
 */
@Composable
internal fun MorningFeedBriefingStrip(
    briefing: AgentBriefing,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onApplyWeatherInStudio: (() -> Unit)? = null,
    onUpdateWeatherPlan: (() -> Unit)? = null,
    onMarkLaundryClean: (() -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val isWeather = briefing.type == AgentBriefingType.WEATHER_SHIFT_ALERT
    val tagPrefix = if (isWeather) "weather_briefing" else "laundry_briefing"

    Surface(
        shape = RectangleShape,
        color = if (isWeather) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.24f)
        } else {
            semantic.studioCard
        },
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("briefing_strip_${briefing.id}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isWeather) "WEATHER SHIFT ALERT" else "LAUNDRY UNBLOCK",
                        style = FitFolioEditorialText.eyebrow,
                        color = if (isWeather) MaterialTheme.colorScheme.error else semantic.bronzeAccent,
                        maxLines = 1,
                    )
                    val metaText = when {
                        isWeather && briefing.targetDateIso != null -> briefing.targetDateIso!!
                        !isWeather && briefing.scoreImpact != null ->
                            "+${briefing.scoreImpact!!.roundToInt()} >= 85"
                        else -> null
                    }
                    if (metaText != null) {
                        Text(
                            text = metaText,
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                Text(
                    text = briefing.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (briefing.diffMutations.isNotEmpty()) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    briefing.diffMutations.forEachIndexed { idx, mutation ->
                        AgentDiffMutationRow(
                            mutation = mutation,
                            showBottomDivider = idx < briefing.diffMutations.lastIndex,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isWeather) {
                        if (onApplyWeatherInStudio != null) {
                            Button(
                                onClick = {
                                    AtelierHaptics.confirm(view)
                                    onApplyWeatherInStudio()
                                },
                                enabled = !isBusy,
                                shape = ARCHITECTURAL_BUTTON_SHAPE,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                elevation = ButtonDefaults.buttonElevation(
                                    defaultElevation = 0.dp,
                                    pressedElevation = 0.dp,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .testTag("${tagPrefix}_apply_studio"),
                            ) {
                                Text("Apply in Studio", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            }
                        }
                        if (onUpdateWeatherPlan != null) {
                            OutlinedButton(
                                onClick = {
                                    AtelierHaptics.confirm(view)
                                    onUpdateWeatherPlan()
                                },
                                enabled = !isBusy,
                                shape = ARCHITECTURAL_BUTTON_SHAPE,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .testTag("${tagPrefix}_update_plan"),
                            ) {
                                Text("Update Plan", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                    } else if (onMarkLaundryClean != null) {
                        Button(
                            onClick = {
                                AtelierHaptics.confirm(view)
                                onMarkLaundryClean()
                            },
                            enabled = !isBusy,
                            shape = ARCHITECTURAL_BUTTON_SHAPE,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("${tagPrefix}_mark_clean"),
                        ) {
                            Text("Mark Clean", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    TextButton(
                        onClick = onDismiss,
                        enabled = !isBusy,
                        shape = ARCHITECTURAL_BUTTON_SHAPE,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("${tagPrefix}_dismiss"),
                    ) {
                        Text(
                            text = "Dismiss",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

private fun formatTabularScoreDelta(delta: Double): String {
    val sign = when {
        delta > 0.0 -> "+"
        delta < 0.0 -> "-"
        else -> ""
    }
    val absVal = abs(delta)
    val valueText = if (absVal % 1.0 == 0.0) "${absVal.toInt()}" else String.format(java.util.Locale.US, "%.1f", absVal)
    val unit = if (absVal == 1.0) "pt" else "pts"
    return "$sign$valueText $unit"
}
