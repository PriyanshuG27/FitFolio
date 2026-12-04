package com.fitfolio.feature.morningfeed.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierPillChip
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import kotlin.math.roundToInt

@Composable
fun CalendarRoute(
    onBack: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenMannequinStudio: ((PlannedOutfit) -> Unit)? = null,
    viewModel: CalendarViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    CalendarScreen(
        uiState = uiState,
        onBackClick = onBack,
        onOpenGarmentDetail = onOpenGarmentDetail,
        onSelectDate = viewModel::selectDate,
        onSelectLane = viewModel::selectLane,
        onToggleMonthExpanded = viewModel::toggleMonthExpanded,
        onStepPeriod = viewModel::stepPeriod,
        onJumpToToday = viewModel::jumpToToday,
        onRefreshWeeklyForecast = viewModel::refreshWeeklyForecast,
        onAutoPlanDay = { viewModel.autoPlanDay() },
        onClearPlannedOutfit = { viewModel.clearPlannedOutfit() },
        onMarkPlannedAsWorn = { viewModel.markPlannedAsWorn() },
        onSavePlannedAsFavorite = { viewModel.savePlannedAsFavorite() },
        onSaveLogAsFavorite = viewModel::saveLogAsFavorite,
        onScheduleFavoriteToSelectedDay = { favId -> viewModel.scheduleFavoriteToDate(favId) },
        onDeleteFavorite = viewModel::deleteFavorite,
        onDismissBanner = viewModel::dismissBanner,
        onOpenMannequinStudio = onOpenMannequinStudio,
        modifier = modifier,
    )
}

@Composable
fun CalendarScreen(
    uiState: CalendarUiState,
    onBackClick: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onSelectDate: (String) -> Unit,
    onSelectLane: (OccasionLane) -> Unit,
    onToggleMonthExpanded: () -> Unit,
    onStepPeriod: (Int) -> Unit,
    onJumpToToday: () -> Unit,
    onRefreshWeeklyForecast: () -> Unit,
    onAutoPlanDay: () -> Unit,
    onClearPlannedOutfit: () -> Unit,
    onMarkPlannedAsWorn: () -> Unit,
    onSavePlannedAsFavorite: () -> Unit,
    onSaveLogAsFavorite: (com.fitfolio.core.model.OutfitLog) -> Unit,
    onScheduleFavoriteToSelectedDay: (String) -> Unit,
    onDeleteFavorite: (String) -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMannequinStudio: ((PlannedOutfit) -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "WARDROBE PLANNER",
                title = "Outfit Calendar",
                subtitle = uiState.weatherLocationName?.let { "${uiState.displayedMonthTitle} • $it" }
                    ?: uiState.displayedMonthTitle,
                onBackClick = onBackClick,
                actions = {
                    if (uiState.selectedDateIso != uiState.todayIso && uiState.todayIso.isNotBlank()) {
                        AtelierPillChip(
                            label = "Today",
                            selected = false,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onJumpToToday()
                            },
                        )
                    }
                    Surface(
                        onClick = onRefreshWeeklyForecast,
                        enabled = !uiState.isRefreshingForecast,
                        shape = CircleShape,
                        color = semantic.studioCard,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .size(38.dp)
                            .pressableScale(enabled = !uiState.isRefreshingForecast, pressedScale = 0.92f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (uiState.isRefreshingForecast) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh 7-day forecast",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            AtelierNoticeBanner(
                text = uiState.feedbackBanner,
                onDismiss = onDismissBanner,
            )

            if (uiState.isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    AtelierPulseIndicator()
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("calendar_lazy_list"),
                ) {
                    item(key = "calendar_grid") {
                        CalendarPeriodCard(
                            monthTitle = uiState.displayedMonthTitle,
                            isMonthExpanded = uiState.isMonthExpanded,
                            dayCells = uiState.dayCells,
                            onSelectDate = onSelectDate,
                            onToggleMonthExpanded = onToggleMonthExpanded,
                            onStepPeriod = onStepPeriod,
                        )
                    }

                    item(key = "selected_day_header") {
                        SelectedDaySummaryRow(
                            selectedDateIso = uiState.selectedDateIso,
                            todayIso = uiState.todayIso,
                            forecast = uiState.selectedDayForecast,
                        )
                    }

                    item(key = "planned_outfit_section") {
                        PlannedDaySectionCard(
                            uiState = uiState,
                            onSelectLane = onSelectLane,
                            onAutoPlanDay = onAutoPlanDay,
                            onClearPlannedOutfit = onClearPlannedOutfit,
                            onMarkPlannedAsWorn = onMarkPlannedAsWorn,
                            onSavePlannedAsFavorite = onSavePlannedAsFavorite,
                            onOpenGarmentDetail = onOpenGarmentDetail,
                            onOpenMannequinStudio = onOpenMannequinStudio,
                        )
                    }

                    if (uiState.selectedDayWornLogs.isNotEmpty()) {
                        item(key = "worn_history_header") {
                            Text(
                                text = "WORN ON THIS DAY (${uiState.selectedDayWornLogs.size})",
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.bronzeAccent,
                                modifier = Modifier.padding(top = 4.dp, start = 2.dp),
                            )
                        }
                        items(
                            items = uiState.selectedDayWornLogs,
                            key = { "worn_${it.log.id}" },
                        ) { entry ->
                            WornHistoryCard(
                                entry = entry,
                                isBusy = uiState.isSubmittingAction,
                                onOpenGarmentDetail = onOpenGarmentDetail,
                                onSaveAsFavorite = { onSaveLogAsFavorite(entry.log) },
                            )
                        }
                    }

                    item(key = "favorites_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, start = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "SAVED FAVORITES (${uiState.favorites.size})",
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.bronzeAccent,
                            )
                        }
                    }

                    if (uiState.favorites.isEmpty()) {
                        item(key = "favorites_empty") {
                            AtelierStudioCard(
                                containerColor = semantic.studioCard,
                                contentPadding = PaddingValues(14.dp),
                            ) {
                                Text(
                                    text = "No favorite looks saved yet. Tap the heart icon on any outfit in Morning Feed or save a planned look above.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(
                            items = uiState.favorites,
                            key = { "fav_${it.favorite.id}" },
                        ) { favUi ->
                            FavoriteLookCard(
                                favUi = favUi,
                                selectedDateLabel = CalendarDateUtil.formatShortDate(uiState.selectedDateIso),
                                isBusy = uiState.isSubmittingAction,
                                onOpenGarmentDetail = onOpenGarmentDetail,
                                onScheduleToSelectedDay = {
                                    onScheduleFavoriteToSelectedDay(favUi.favorite.id)
                                },
                                onDeleteFavorite = {
                                    onDeleteFavorite(favUi.favorite.id)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarPeriodCard(
    monthTitle: String,
    isMonthExpanded: Boolean,
    dayCells: List<CalendarDayCellUi>,
    onSelectDate: (String) -> Unit,
    onToggleMonthExpanded: () -> Unit,
    onStepPeriod: (Int) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val prefersReducedMotion = rememberPrefersReducedMotion()

    AtelierStudioCard(
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(12.dp),
        modifier = Modifier.animateContentSize(
            animationSpec = if (prefersReducedMotion) {
                snap()
            } else {
                spring(
                    dampingRatio = FitFolioMotion.WeightedSpring.dampingRatio,
                    stiffness = FitFolioMotion.WeightedSpring.stiffness,
                )
            },
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onStepPeriod(-1)
                    },
                    shape = CircleShape,
                    color = semantic.cutoutStage,
                    modifier = Modifier
                        .size(32.dp)
                        .pressableScale(pressedScale = 0.92f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Previous period",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    text = monthTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onStepPeriod(1)
                    },
                    shape = CircleShape,
                    color = semantic.cutoutStage,
                    modifier = Modifier
                        .size(32.dp)
                        .pressableScale(pressedScale = 0.92f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Next period",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            AtelierPillChip(
                label = if (isMonthExpanded) "Week" else "Month",
                selected = isMonthExpanded,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleMonthExpanded()
                },
                modifier = Modifier.testTag("calendar_view_mode_toggle"),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CalendarDateUtil.WEEKDAY_HEADERS.forEach { dow ->
                Text(
                    text = dow,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            dayCells.chunked(7).forEach { weekRow ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    weekRow.forEach { cell ->
                        CalendarDayCell(
                            cell = cell,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectDate(cell.dateIso)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDayCell(
    cell: CalendarDayCellUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val colorSpec = if (prefersReducedMotion) {
        snap<Color>()
    } else {
        tween(durationMillis = 180, easing = FitFolioMotion.EditorialEase)
    }
    val targetBgColor = when {
        cell.isSelected -> MaterialTheme.colorScheme.primary
        cell.isToday -> semantic.bronzeSoft
        else -> semantic.cutoutStage.copy(alpha = if (cell.isInDisplayedMonth) 0.72f else 0.32f)
    }
    val targetBorderColor = when {
        cell.isSelected -> MaterialTheme.colorScheme.primary
        cell.isToday -> semantic.bronzeAccent
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val bgColor by animateColorAsState(
        targetValue = targetBgColor,
        animationSpec = colorSpec,
        label = "calendarDayBg",
    )
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = colorSpec,
        label = "calendarDayBorder",
    )
    val textColor = when {
        cell.isSelected -> MaterialTheme.colorScheme.onPrimary
        cell.isInDisplayedMonth -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (cell.isSelected || cell.isToday) 1.dp else 0.5.dp,
            color = borderColor,
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .pressableScale(pressedScale = 0.94f)
            .testTag("calendar_day_${cell.dateIso}")
            .semantics { selected = cell.isSelected },
    ) {
        Column(
            modifier = Modifier.padding(vertical = 5.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = cell.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = textColor,
                maxLines = 1,
            )
            if (cell.forecast != null) {
                val isRainy = cell.forecast.precipProbPct >= 50
                Text(
                    text = if (isRainy) "${cell.forecast.tempMaxC.roundToInt()}°☂" else "${cell.forecast.tempMaxC.roundToInt()}°",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (cell.isSelected) {
                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (cell.hasPlannedOutfit) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(
                                if (cell.isSelected) MaterialTheme.colorScheme.onPrimary
                                else semantic.bronzeAccent,
                            ),
                    )
                }
                if (cell.woreCount > 0) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(
                                if (cell.isSelected) MaterialTheme.colorScheme.onPrimary
                                else semantic.scorePositiveContent,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectedDaySummaryRow(
    selectedDateIso: String,
    todayIso: String,
    forecast: DailyWeatherForecast?,
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val label = CalendarDateUtil.formatShortDate(selectedDateIso)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(end = 8.dp),
        ) {
            AnimatedContent(
                targetState = label,
                transitionSpec = {
                    if (prefersReducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween(durationMillis = 220, easing = FitFolioMotion.EditorialEase)) togetherWith
                            fadeOut(tween(durationMillis = 150, easing = FitFolioMotion.EditorialEase)))
                            .using(SizeTransform(clip = false))
                    }
                },
                label = "selectedDayLabel",
            ) { dayLabel ->
                Text(
                    text = dayLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            AnimatedVisibility(
                visible = selectedDateIso == todayIso,
                enter = if (prefersReducedMotion) {
                    EnterTransition.None
                } else {
                    fadeIn(tween(durationMillis = 180, easing = FitFolioMotion.EditorialEase))
                },
                exit = if (prefersReducedMotion) {
                    ExitTransition.None
                } else {
                    fadeOut(tween(durationMillis = 140, easing = FitFolioMotion.EditorialEase))
                },
            ) {
                Surface(
                    shape = CircleShape,
                    color = semantic.bronzeSoft,
                ) {
                    Text(
                        text = "Today",
                        style = MaterialTheme.typography.labelSmall,
                        color = semantic.bronzeAccent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
        if (forecast != null) {
            Surface(
                shape = CircleShape,
                color = semantic.studioCard,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                val summaryPart = forecast.conditionSummary.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EditorialRollingCounter(
                        value = forecast.tempMinC.roundToInt(),
                        suffix = "–",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EditorialRollingCounter(
                        value = forecast.tempMaxC.roundToInt(),
                        suffix = "°C",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = " • ${forecast.precipProbPct}% rain$summaryPart",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlannedDaySectionCard(
    uiState: CalendarUiState,
    onSelectLane: (OccasionLane) -> Unit,
    onAutoPlanDay: () -> Unit,
    onClearPlannedOutfit: () -> Unit,
    onMarkPlannedAsWorn: () -> Unit,
    onSavePlannedAsFavorite: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onOpenMannequinStudio: ((PlannedOutfit) -> Unit)?,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val plannedUi = uiState.selectedPlannedOutfit
    val cachedHeroByDate = remember { mutableStateMapOf<String, CalendarPlannedOutfitUi?>() }
    SideEffect {
        if (cachedHeroByDate.size > 4) {
            cachedHeroByDate.keys
                .filter { it != uiState.selectedDateIso }
                .drop(1)
                .forEach { cachedHeroByDate.remove(it) }
        }
        cachedHeroByDate[uiState.selectedDateIso] = plannedUi
    }

    AtelierStudioCard(
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.animateContentSize(
            animationSpec = if (prefersReducedMotion) {
                snap()
            } else {
                spring(
                    dampingRatio = FitFolioMotion.WeightedSpring.dampingRatio,
                    stiffness = FitFolioMotion.WeightedSpring.stiffness,
                )
            },
        ),
    ) {
        Text(
            text = "PLANNED LOOK",
            style = FitFolioEditorialText.eyebrow,
            color = semantic.bronzeAccent,
        )
        Spacer(modifier = Modifier.height(6.dp))

        AnimatedContent(
            targetState = uiState.selectedDateIso,
            transitionSpec = {
                if (prefersReducedMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val enter = fadeIn(
                        animationSpec = tween(durationMillis = 240, easing = FitFolioMotion.EditorialEase),
                    ) + slideInVertically(
                        animationSpec = tween(durationMillis = 240, easing = FitFolioMotion.EditorialEase),
                    ) { height -> (height / 14).coerceAtLeast(8) }
                    val exit = fadeOut(
                        animationSpec = tween(durationMillis = 160, easing = FitFolioMotion.EditorialEase),
                    )
                    (enter togetherWith exit).using(SizeTransform(clip = false))
                }
            },
            label = "plannedDayHeroSwitch",
            modifier = Modifier.fillMaxWidth(),
        ) { targetDateIso ->
            val heroPlanned = if (targetDateIso == uiState.selectedDateIso) {
                plannedUi
            } else {
                cachedHeroByDate[targetDateIso]
            }
            val isFutureDay = uiState.todayIso.isNotBlank() && targetDateIso > uiState.todayIso

            Column(modifier = Modifier.fillMaxWidth()) {
                if (heroPlanned != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.scorePositiveContainer,
                        ) {
                            Text(
                                text = heroPlanned.planned.lane.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = semantic.scorePositiveContent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        heroPlanned.resolvedCandidate?.let { cand ->
                            EditorialRollingCounter(
                                value = cand.score.roundToInt(),
                                suffix = " Match",
                                style = MaterialTheme.typography.labelLarge,
                                color = semantic.scorePositiveContent,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    GarmentThumbnailStrip(
                        garments = heroPlanned.garments,
                        onOpenGarmentDetail = onOpenGarmentDetail,
                    )

                    heroPlanned.planned.notes?.takeIf { it.isNotBlank() }?.let { note ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (!heroPlanned.allCleanAndPresent) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Some pieces are missing or currently in laundry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.laundryContent,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!isFutureDay && heroPlanned.allCleanAndPresent) {
                            Button(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onMarkPlannedAsWorn()
                                },
                                enabled = !uiState.isSubmittingAction,
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Wore This", maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSavePlannedAsFavorite()
                            },
                            enabled = !uiState.isSubmittingAction,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Favorite", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onClearPlannedOutfit()
                            },
                            enabled = !uiState.isSubmittingAction,
                            shape = CircleShape,
                        ) {
                            Text("Clear", maxLines = 1)
                        }
                    }
                    if (onOpenMannequinStudio != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { onOpenMannequinStudio(heroPlanned.planned) },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_layers),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open in Mannequin Studio", maxLines = 1)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                } else {
                    Text(
                        text = "No outfit scheduled for this day yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
        }

        OccasionLaneSelector(
            selectedLane = uiState.selectedLane,
            onSelectLane = onSelectLane,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onAutoPlanDay,
            enabled = !uiState.isAutoPlanning && !uiState.isSubmittingAction,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
                .testTag("auto_plan_day_button")
                .pressableScale(enabled = !uiState.isAutoPlanning),
        ) {
            if (uiState.isAutoPlanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Planning...", maxLines = 1)
            } else {
                Icon(
                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_sparkles),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (plannedUi == null) "Auto-Plan Day" else "Re-Plan Day",
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun WornHistoryCard(
    entry: CalendarWornLogUi,
    isBusy: Boolean,
    onOpenGarmentDetail: (String) -> Unit,
    onSaveAsFavorite: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    AtelierStudioCard(
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.summaryTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val tempNote = entry.log.tempC?.let { " • ${it.roundToInt()}°C" }.orEmpty()
                Text(
                    text = "${entry.log.lane.displayName}$tempNote",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onSaveAsFavorite,
                enabled = !isBusy,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Save", style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        GarmentThumbnailStrip(
            garments = entry.garments,
            onOpenGarmentDetail = onOpenGarmentDetail,
        )
    }
}

@Composable
private fun FavoriteLookCard(
    favUi: CalendarFavoriteUi,
    selectedDateLabel: String,
    isBusy: Boolean,
    onOpenGarmentDetail: (String) -> Unit,
    onScheduleToSelectedDay: () -> Unit,
    onDeleteFavorite: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    AtelierStudioCard(
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = favUi.favorite.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = favUi.favorite.lane.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onScheduleToSelectedDay,
                    enabled = !isBusy,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("schedule_favorite_${favUi.favorite.id}"),
                ) {
                    Text("Plan for $selectedDateLabel", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                IconButton(
                    onClick = onDeleteFavorite,
                    enabled = !isBusy,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Delete favorite ${favUi.favorite.title}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        GarmentThumbnailStrip(
            garments = favUi.garments,
            onOpenGarmentDetail = onOpenGarmentDetail,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GarmentThumbnailStrip(
    garments: List<Garment>,
    onOpenGarmentDetail: (String) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        garments.forEach { garment ->
            Surface(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenGarmentDetail(garment.id)
                },
                shape = RoundedCornerShape(14.dp),
                color = FitFolioThemeTokens.semantic.cutoutStage,
                border = BorderStroke(1.dp, FitFolioThemeTokens.semantic.cutoutBorder),
                modifier = Modifier.pressableScale(pressedScale = 0.96f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CutoutImage(
                        imageCutoutPath = garment.imageCutoutPath,
                        contentDescription = garment.name,
                        slotFallback = garment.slot,
                        cornerRadius = 10.dp,
                        showFrame = false,
                        sharedKey = atelierGarmentSharedKey(garment.id, "garment_hero"),
                        modifier = Modifier.size(34.dp),
                    )
                    Column {
                        Text(
                            text = garment.name,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = garment.slot.displayName(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
