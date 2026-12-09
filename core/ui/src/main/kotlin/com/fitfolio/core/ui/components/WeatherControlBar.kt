package com.fitfolio.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.EditorialUnderlinedTabs
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import kotlin.math.roundToInt

/**
 * 5-lane daily editorial hairline-underlined tab selector ordered for quick morning switching.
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
    if (availableLanes.isEmpty()) return
    EditorialUnderlinedTabs(
        options = availableLanes.map { it.displayName },
        selectedIndex = availableLanes.indexOf(selectedLane).coerceAtLeast(0),
        onSelectIndex = { index ->
            availableLanes.getOrNull(index)?.let(onSelectLane)
        },
        modifier = modifier,
        scrollable = true,
    )
}

/**
 * Compact flat architectural weather readout summarizing cached/manual offline conditions (`21°C · Dry`).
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
        append(" · ")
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
        shape = androidx.compose.foundation.shape.CircleShape,
        color = semantic.studioCard,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        shadowElevation = 1.dp,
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
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val clampedWeatherTemp = currentWeather.tempC.toFloat().coerceIn(5f, 38f)
    val sliderState = rememberSliderState(
        value = clampedWeatherTemp,
        trackRange = 5f..38f,
    )
    var isRainy by remember(currentWeather) {
        mutableStateOf(currentWeather.precipProb > 50.0)
    }
    LaunchedEffect(clampedWeatherTemp) {
        sliderState.value = clampedWeatherTemp
    }
    val tempSlider = sliderState.value

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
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
                OpenMeteoLiveWeatherSection(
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
                WeatherPresetButton("Cool 14°C") {
                    sliderState.value = 14f
                    isRainy = false
                }
                WeatherPresetButton("Mild 21°C") {
                    sliderState.value = 21f
                    isRainy = false
                }
                WeatherPresetButton("Warm 28°C") {
                    sliderState.value = 28f
                    isRainy = false
                }
                WeatherPresetButton("Rainy 18°C") {
                    sliderState.value = 18f
                    isRainy = true
                }
            }

            EditorialSection(
                containerColor = FitFolioThemeTokens.semantic.studioCard,
                showTopDivider = true,
                showBottomDivider = true,
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Temperature", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "${tempSlider.roundToInt()}°C",
                        style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    state = sliderState,
                    onValueChange = { value -> sliderState.value = value },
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

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )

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
                shape = RoundedCornerShape(14.dp),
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
private fun WeatherPresetButton(
    label: String,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        shape = androidx.compose.foundation.shape.CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        modifier = Modifier.defaultMinSize(minHeight = 36.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

@Composable
private fun OpenMeteoLiveWeatherSection(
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
    EditorialSection(
        containerColor = FitFolioThemeTokens.semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(bottom = 16.dp),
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
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (isRefreshingWeather) {
                        AtelierLoadingIndicator(
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Syncing")
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_fitfolio_refresh),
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
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    shadowElevation = 0.dp,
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
                        WeatherPresetButton(
                            label = preset,
                            onClick = { onSelectPresetCity(preset) },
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
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_fitfolio_search),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        when {
                            isSearchingCity -> {
                                AtelierLoadingIndicator(
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            citySearchQuery.isNotEmpty() -> {
                                IconButton(onClick = { onCitySearchQueryChange("") }) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_fitfolio_close),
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
                            WeatherPresetButton(
                                label = label,
                                onClick = { onSelectSearchedCity(index) },
                            )
                        }
                    }
                }
            }
        }
    }
}
