package com.fitfolio.core.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.ui.R
import kotlin.math.roundToInt

/**
 * 5-lane daily selector strip ordered for quick morning switching.
 */
@Composable
fun OccasionLaneSelector(
    selectedLane: OccasionLane,
    onSelectLane: (OccasionLane) -> Unit,
    modifier: Modifier = Modifier,
    availableLanes: List<OccasionLane> = listOf(
        OccasionLane.COLLEGE,
        OccasionLane.REGULAR,
        OccasionLane.GYM,
        OccasionLane.DATE,
        OccasionLane.OUTING,
    ),
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        availableLanes.forEach { lane ->
            FilterChip(
                selected = lane == selectedLane,
                onClick = { onSelectLane(lane) },
                label = { Text(lane.displayName, maxLines = 1) },
            )
        }
    }
}

/**
 * Compact weather status pill summarizing cached/manual offline conditions (`18°C • Dry`).
 */
@Composable
fun WeatherPill(
    weather: WeatherContext,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRainy = weather.precipProb > 50.0
    val label = buildString {
        append("${weather.tempC.roundToInt()}°C")
        append(" • ")
        if (isRainy) {
            append("Rain ${weather.precipProb.roundToInt()}%")
        } else {
            append("Dry")
        }
    }

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_fitfolio_weather),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * Offline weather override sheet allowing instant testing of warmth (<16C / >24C)
 * and rain (>50% suede/canvas veto) rules without network permissions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherOverrideSheet(
    currentWeather: WeatherContext,
    onApplyWeather: (tempC: Double, precipProb: Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tempSlider by remember(currentWeather) {
        mutableFloatStateOf(currentWeather.tempC.toFloat().coerceIn(5f, 38f))
    }
    var isRainy by remember(currentWeather) {
        mutableStateOf(currentWeather.precipProb > 50.0)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Local Weather Context",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = "Adjust temperature & rain locally to filter layers and rain-sensitive footwear.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(
                    onClick = {
                        tempSlider = 14f
                        isRainy = false
                    },
                    label = { Text("Cool 14°C") },
                )
                AssistChip(
                    onClick = {
                        tempSlider = 21f
                        isRainy = false
                    },
                    label = { Text("Mild 21°C") },
                )
                AssistChip(
                    onClick = {
                        tempSlider = 28f
                        isRainy = false
                    },
                    label = { Text("Warm 28°C") },
                )
                AssistChip(
                    onClick = {
                        tempSlider = 18f
                        isRainy = true
                    },
                    label = { Text("Rainy 18°C") },
                )
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Temperature", style = MaterialTheme.typography.labelLarge)
                    Text("${tempSlider.roundToInt()}°C", style = MaterialTheme.typography.labelLarge)
                }
                Slider(
                    value = tempSlider,
                    onValueChange = { tempSlider = it },
                    valueRange = 5f..38f,
                )
                val warmthNote = when {
                    tempSlider < 16f -> "Below 16°C: requires mid/heavy top or layer"
                    tempSlider > 24f -> "Above 24°C: blocks heavy winter layers"
                    else -> "Moderate weather: all warmth tiers eligible"
                }
                Text(
                    text = warmthNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Rain / Wet Streets (>50%)", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "Hides suede boots & rain-sensitive footwear",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = isRainy,
                    onCheckedChange = { isRainy = it },
                )
            }

            Button(
                onClick = {
                    onApplyWeather(tempSlider.roundToInt().toDouble(), if (isRainy) 75.0 else 10.0)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Apply Weather")
            }
        }
    }
}
