package com.fitfolio.feature.morningfeed.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.AtelierMicroBurst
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
    val view = LocalView.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val headerTypography = MaterialTheme.typography.copy(
                bodySmall = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            )
            MaterialTheme(typography = headerTypography) {
                AtelierTopHeader(
                    eyebrow = "WARDROBE PLANNER",
                    title = "Outfit Calendar",
                    subtitle = uiState.weatherLocationName?.let { "${uiState.displayedMonthTitle} · $it" }
                        ?: uiState.displayedMonthTitle,
                    onBackClick = onBackClick,
                    actions = {
                        if (uiState.selectedDateIso != uiState.todayIso && uiState.todayIso.isNotBlank()) {
                            Surface(
                                onClick = {
                                    AtelierHaptics.segmentTick(view)
                                    onJumpToToday()
                                },
                                shape = CircleShape,
                                color = semantic.studioCard,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                ),
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .pressableScale(pressedScale = 0.95f),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Today",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = onRefreshWeeklyForecast,
                            enabled = !uiState.isRefreshingForecast,
                            shape = CircleShape,
                            color = semantic.studioCard,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            ),
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .size(40.dp)
                                .pressableScale(enabled = !uiState.isRefreshingForecast, pressedScale = 0.92f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (uiState.isRefreshingForecast) {
                                    AtelierLoadingIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = LocalContentColor.current,
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_refresh),
                                        contentDescription = "Refresh 7-day forecast",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    },
                )
            }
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
                    contentPadding = PaddingValues(top = 6.dp, bottom = 124.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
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
                        val prefersReducedMotion = rememberPrefersReducedMotion()
                        AnimatedContent(
                            targetState = uiState,
                            contentKey = { it.selectedDateIso },
                            transitionSpec = {
                                if (prefersReducedMotion) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    (fadeIn(tween(180, easing = FitFolioMotion.EditorialEase)) +
                                        slideInVertically(tween(200, easing = FitFolioMotion.EditorialEase)) { it / 14 }) togetherWith
                                        (fadeOut(tween(130, easing = FitFolioMotion.EditorialEase)) +
                                            slideOutVertically(tween(140, easing = FitFolioMotion.EditorialEase)) { -it / 16 })
                                }
                            },
                            label = "calendarSelectedDayTransition",
                        ) { animatedUiState ->
                            PlannedDaySectionCard(
                                uiState = animatedUiState,
                                onSelectLane = onSelectLane,
                                onAutoPlanDay = onAutoPlanDay,
                                onClearPlannedOutfit = onClearPlannedOutfit,
                                onMarkPlannedAsWorn = onMarkPlannedAsWorn,
                                onSavePlannedAsFavorite = onSavePlannedAsFavorite,
                                onOpenGarmentDetail = onOpenGarmentDetail,
                                onOpenMannequinStudio = onOpenMannequinStudio,
                            )
                        }
                    }

                    if (uiState.selectedDayWornLogs.isNotEmpty()) {
                        item(key = "worn_history_header") {
                            Text(
                                text = "WORN ON THIS DAY (${uiState.selectedDayWornLogs.size})",
                                style = FitFolioEditorialText.eyebrow.copy(fontFeatureSettings = "tnum"),
                                color = semantic.bronzeAccent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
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
                        Text(
                            text = "SAVED FAVORITES (${uiState.favorites.size})",
                            style = FitFolioEditorialText.eyebrow.copy(fontFeatureSettings = "tnum"),
                            color = semantic.bronzeAccent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
                        )
                    }

                    if (uiState.favorites.isEmpty()) {
                        item(key = "favorites_empty") {
                            EditorialSection(
                                containerColor = semantic.studioCard,
                                showTopDivider = false,
                                showBottomDivider = true,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "No saved favorites yet. Heart any look on Today or save a planned look above.",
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
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    var periodDirection by remember { mutableIntStateOf(1) }

    EditorialSection(
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .animateContentSize(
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = {
                        periodDirection = -1
                        AtelierHaptics.segmentTick(view)
                        onStepPeriod(-1)
                    },
                    shape = CircleShape,
                    color = semantic.cutoutStage,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    ),
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .size(34.dp)
                        .pressableScale(pressedScale = 0.92f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_left),
                            contentDescription = "Previous period",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = monthTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    onClick = {
                        periodDirection = 1
                        AtelierHaptics.segmentTick(view)
                        onStepPeriod(1)
                    },
                    shape = CircleShape,
                    color = semantic.cutoutStage,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    ),
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .size(34.dp)
                        .pressableScale(pressedScale = 0.92f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_right),
                            contentDescription = "Next period",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Surface(
                onClick = {
                    AtelierHaptics.toggle(view, checked = !isMonthExpanded)
                    onToggleMonthExpanded()
                },
                selected = isMonthExpanded,
                shape = CircleShape,
                color = if (isMonthExpanded) MaterialTheme.colorScheme.primary else semantic.studioCard,
                contentColor = if (isMonthExpanded) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (isMonthExpanded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    },
                ),
                shadowElevation = if (isMonthExpanded) 1.dp else 0.dp,
                modifier = Modifier
                    .defaultMinSize(minHeight = 32.dp)
                    .pressableScale(pressedScale = 0.95f)
                    .testTag("calendar_view_mode_toggle"),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isMonthExpanded) "Week" else "Month",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CalendarDateUtil.WEEKDAY_HEADERS.forEach { dow ->
                Text(
                    text = dow.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))

        AnimatedContent(
            targetState = Pair(monthTitle, dayCells.firstOrNull()?.dateIso),
            transitionSpec = {
                if (prefersReducedMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val dir = periodDirection
                    (fadeIn(tween(200, easing = FitFolioMotion.EditorialEase)) +
                        slideInHorizontally(tween(220, easing = FitFolioMotion.EditorialEase)) { w -> (w / 5) * dir }) togetherWith
                        (fadeOut(tween(150, easing = FitFolioMotion.EditorialEase)) +
                            slideOutHorizontally(tween(180, easing = FitFolioMotion.EditorialEase)) { w -> (-w / 5) * dir })
                }
            },
            label = "calendarPeriodSlideGrid",
        ) { _ ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                dayCells.chunked(7).forEach { weekRow ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        weekRow.forEach { cell ->
                            CalendarDayCell(
                                cell = cell,
                                onClick = { onSelectDate(cell.dateIso) },
                                modifier = Modifier.weight(1f),
                            )
                        }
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
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val colorSpec = if (prefersReducedMotion) {
        snap<Color>()
    } else {
        tween(durationMillis = 180, easing = FitFolioMotion.EditorialEase)
    }
    val bubbleScale by animateFloatAsState(
        targetValue = if (cell.isSelected) 1.08f else 1f,
        animationSpec = if (prefersReducedMotion) snap() else FitFolioMotion.MagneticSpring,
        label = "calendarDayScale",
    )
    val targetBgColor = when {
        cell.isSelected -> MaterialTheme.colorScheme.primary
        cell.isToday -> semantic.bronzeSoft
        else -> Color.Transparent
    }
    val bgColor by animateColorAsState(
        targetValue = targetBgColor,
        animationSpec = colorSpec,
        label = "calendarDayBg",
    )
    val textColor = when {
        cell.isSelected -> MaterialTheme.colorScheme.onPrimary
        cell.isToday -> semantic.bronzeAccent
        cell.isInDisplayedMonth -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    Surface(
        onClick = {
            AtelierHaptics.segmentTick(view)
            onClick()
        },
        shape = RoundedCornerShape(14.dp),
        color = Color.Transparent,
        shadowElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .pressableScale(pressedScale = 0.94f)
            .testTag("calendar_day_${cell.dateIso}")
            .semantics { selected = cell.isSelected },
    ) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .graphicsLayer {
                        scaleX = bubbleScale
                        scaleY = bubbleScale
                    }
                    .clip(CircleShape)
                    .background(bgColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = cell.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = textColor,
                    maxLines = 1,
                )
            }
            if (cell.forecast != null) {
                val isRainy = cell.forecast.precipProbPct >= 50
                Text(
                    text = if (isRainy) "${cell.forecast.tempMaxC.roundToInt()}°☂" else "${cell.forecast.tempMaxC.roundToInt()}°",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (cell.isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth(0.58f)
                    .height(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (cell.hasPlannedOutfit) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(semantic.bronzeAccent),
                    )
                }
                if (cell.woreCount > 0) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
                if (!cell.hasPlannedOutfit && cell.woreCount == 0 && cell.isToday) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(semantic.bronzeAccent.copy(alpha = 0.55f)),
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
    EditorialSection(
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                        style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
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
                    Text(
                        text = "· TODAY",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                        maxLines = 1,
                    )
                }
            }
            if (forecast != null) {
                val summaryPart = forecast.conditionSummary.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EditorialRollingCounter(
                        value = forecast.tempMinC.roundToInt(),
                        suffix = "–",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EditorialRollingCounter(
                        value = forecast.tempMaxC.roundToInt(),
                        suffix = "°C",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = " · ${forecast.precipProbPct}% rain$summaryPart",
                        style = FitFolioEditorialText.tabularSpec,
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
    val context = LocalContext.current
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    var woreBurstCount by remember { mutableIntStateOf(0) }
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

    EditorialSection(
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .animateContentSize(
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
                        Text(
                            text = heroPlanned.planned.lane.displayName.uppercase(),
                            style = FitFolioEditorialText.eyebrow,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        heroPlanned.resolvedCandidate?.let { cand ->
                            EditorialRollingCounter(
                                value = cand.score.roundToInt(),
                                suffix = " Match",
                                style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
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
                            Box(modifier = Modifier.weight(1f)) {
                                Button(
                                    onClick = {
                                        AtelierHaptics.playOutfitLoggedSymphony(context, view)
                                        if (!prefersReducedMotion) {
                                            woreBurstCount++
                                        }
                                        onMarkPlannedAsWorn()
                                    },
                                    enabled = !uiState.isSubmittingAction,
                                    shape = RoundedCornerShape(14.dp),
                                    elevation = ButtonDefaults.buttonElevation(
                                        defaultElevation = 1.dp,
                                        pressedElevation = 0.dp,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 44.dp)
                                        .pressableScale(enabled = !uiState.isSubmittingAction),
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Wore This", maxLines = 1)
                                }
                                AtelierMicroBurst(
                                    triggerKey = woreBurstCount,
                                    modifier = Modifier.matchParentSize(),
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                AtelierHaptics.playFavoriteBloomSymphony(context, view)
                                onSavePlannedAsFavorite()
                            },
                            enabled = !uiState.isSubmittingAction,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .pressableScale(enabled = !uiState.isSubmittingAction),
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_heart),
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Favorite", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                AtelierHaptics.reject(view)
                                onClearPlannedOutfit()
                            },
                            enabled = !uiState.isSubmittingAction,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .pressableScale(enabled = !uiState.isSubmittingAction),
                        ) {
                            Text("Clear", maxLines = 1)
                        }
                    }
                    if (onOpenMannequinStudio != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { onOpenMannequinStudio(heroPlanned.planned) },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp),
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
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            elevation = ButtonDefaults.buttonElevation(
                defaultElevation = 1.dp,
                pressedElevation = 0.dp,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("auto_plan_day_button")
                .pressableScale(enabled = !uiState.isAutoPlanning),
        ) {
            if (uiState.isAutoPlanning) {
                AtelierLoadingIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Planning...", maxLines = 1)
            } else {
                Icon(
                    painter = painterResource(
                        if (plannedUi == null) CoreUiR.drawable.ic_fitfolio_plus else CoreUiR.drawable.ic_fitfolio_refresh,
                    ),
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
    EditorialSection(
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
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
                val tempNote = entry.log.tempC?.let { " · ${it.roundToInt()}°C" }.orEmpty()
                Text(
                    text = "${entry.log.lane.displayName}$tempNote",
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onSaveAsFavorite,
                enabled = !isBusy,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_heart),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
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
    EditorialSection(
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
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
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("schedule_favorite_${favUi.favorite.id}"),
                ) {
                    Text(
                        text = "Plan for $selectedDateLabel",
                        style = FitFolioEditorialText.tabularSpec,
                        maxLines = 1,
                    )
                }
                IconButton(
                    onClick = onDeleteFavorite,
                    enabled = !isBusy,
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_delete),
                        contentDescription = "Delete favorite ${favUi.favorite.title}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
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
    val view = LocalView.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        garments.forEach { garment ->
            Surface(
                onClick = {
                    AtelierHaptics.segmentTick(view)
                    onOpenGarmentDetail(garment.id)
                },
                shape = RoundedCornerShape(14.dp),
                color = FitFolioThemeTokens.semantic.cutoutStage,
                border = BorderStroke(
                    1.dp,
                    FitFolioThemeTokens.semantic.cutoutBorder.copy(alpha = 0.8f),
                ),
                shadowElevation = 0.dp,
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
