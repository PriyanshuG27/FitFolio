package com.fitfolio.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import kotlin.math.roundToInt

/**
 * 5-lane daily editorial capsule selector strip ordered for quick morning switching.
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
            AtelierPillChip(
                label = lane.displayName,
                selected = lane == selectedLane,
                onClick = { onSelectLane(lane) },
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
    val semantic = FitFolioThemeTokens.semantic

    Surface(
        onClick = onClick,
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .pressableScale(pressedScale = 0.95f),
        shape = CircleShape,
        color = semantic.studioCard,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_fitfolio_weather),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = semantic.bronzeAccent,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

/**
 * Weather context sheet supporting optional Open-Meteo coarse city live sync (no GPS)
 * alongside instant offline manual overrides for warmth (<16C / >24C) and rain (>50%).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherOverrideSheet(
    currentWeather: WeatherContext,
    onApplyWeather: (tempC: Double, precipProb: Double) -> Unit,
    onDismiss: () -> Unit,
    cityName: String? = null,
    presetCities: List<String> = emptyList(),
    citySearchQuery: String = "",
    citySearchResults: List<String> = emptyList(),
    isRefreshingWeather: Boolean = false,
    isSearchingCity: Boolean = false,
    weatherStatusMessage: String? = null,
    onRefreshLiveWeather: (() -> Unit)? = null,
    onSelectPresetCity: ((String) -> Unit)? = null,
    onCitySearchQueryChange: ((String) -> Unit)? = null,
    onSelectSearchedCity: ((Int) -> Unit)? = null,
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
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (onRefreshLiveWeather != null) {
                OpenMeteoLiveWeatherCard(
                    cityName = cityName,
                    presetCities = presetCities,
                    citySearchQuery = citySearchQuery,
                    citySearchResults = citySearchResults,
                    isRefreshingWeather = isRefreshingWeather,
                    isSearchingCity = isSearchingCity,
                    weatherStatusMessage = weatherStatusMessage,
                    onRefreshLiveWeather = onRefreshLiveWeather,
                    onSelectPresetCity = onSelectPresetCity,
                    onCitySearchQueryChange = onCitySearchQueryChange,
                    onSelectSearchedCity = onSelectSearchedCity,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "CLIMATE CALIBRATION",
                    style = FitFolioEditorialText.eyebrow,
                    color = FitFolioThemeTokens.semantic.bronzeAccent,
                )
                Text(
                    text = "Local Weather Context",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "Adjust temperature & rain locally to filter layers and rain-sensitive footwear.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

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

            AtelierStudioCard(
                containerColor = FitFolioThemeTokens.semantic.studioCard,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Temperature", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "${tempSlider.roundToInt()}°C",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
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

            AtelierStudioCard(
                containerColor = FitFolioThemeTokens.semantic.studioCard,
            ) {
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
            }

            Button(
                onClick = {
                    onApplyWeather(tempSlider.roundToInt().toDouble(), if (isRainy) 75.0 else 10.0)
                    onDismiss()
                },
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .pressableScale(),
            ) {
                Text("Apply Weather")
            }
        }
    }
}

@Composable
private fun OpenMeteoLiveWeatherCard(
    cityName: String?,
    presetCities: List<String>,
    citySearchQuery: String,
    citySearchResults: List<String>,
    isRefreshingWeather: Boolean,
    isSearchingCity: Boolean,
    weatherStatusMessage: String?,
    onRefreshLiveWeather: () -> Unit,
    onSelectPresetCity: ((String) -> Unit)?,
    onCitySearchQueryChange: ((String) -> Unit)?,
    onSelectSearchedCity: ((Int) -> Unit)?,
) {
    AtelierStudioCard(
        containerColor = FitFolioThemeTokens.semantic.studioCard,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Open-Meteo Live Weather (No GPS)",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = cityName?.takeIf { it.isNotBlank() } ?: "City not selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onRefreshLiveWeather,
                    enabled = !isRefreshingWeather,
                    shape = CircleShape,
                ) {
                    if (isRefreshingWeather) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Syncing")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Refresh")
                    }
                }
            }

            if (!weatherStatusMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = FitFolioThemeTokens.semantic.bronzeSoft,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = weatherStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }

            if (presetCities.isNotEmpty() && onSelectPresetCity != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presetCities.forEach { preset ->
                        AssistChip(
                            onClick = { onSelectPresetCity(preset) },
                            label = { Text(preset, maxLines = 1) },
                        )
                    }
                }
            }

            if (onCitySearchQueryChange != null) {
                OutlinedTextField(
                    value = citySearchQuery,
                    onValueChange = onCitySearchQueryChange,
                    label = { Text("Search city") },
                    placeholder = { Text("e.g., Tokyo, London, Mumbai") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        when {
                            isSearchingCity -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                            citySearchQuery.isNotEmpty() -> {
                                IconButton(onClick = { onCitySearchQueryChange("") }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear city query",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (citySearchResults.isNotEmpty() && onSelectSearchedCity != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        citySearchResults.forEachIndexed { index, label ->
                            AssistChip(
                                onClick = { onSelectSearchedCity(index) },
                                label = { Text(label, maxLines = 1) },
                            )
                        }
                    }
                }
            }
        }
    }
}
