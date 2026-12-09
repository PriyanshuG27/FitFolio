package com.fitfolio.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.fitfolio.core.model.OccasionLane

private val WidgetLightColors = lightColorScheme(
    primary = Color(0xFF1F1B17),
    onPrimary = Color(0xFFFAF7F2),
    primaryContainer = Color(0xFFEBE4DA),
    onPrimaryContainer = Color(0xFF1F1B17),
    secondary = Color(0xFF5C5248),
    onSecondary = Color(0xFFFAF7F2),
    secondaryContainer = Color(0xFFEDE6DC),
    onSecondaryContainer = Color(0xFF28221C),
    tertiary = Color(0xFF8C6F56),
    onTertiary = Color(0xFFFDFBF8),
    tertiaryContainer = Color(0xFFF1E6DA),
    onTertiaryContainer = Color(0xFF473322),
    background = Color(0xFFF5F0E8),
    onBackground = Color(0xFF1B1815),
    surface = Color(0xFFFDFBF8),
    onSurface = Color(0xFF1B1815),
    surfaceVariant = Color(0xFFEFEAE2),
    onSurfaceVariant = Color(0xFF645C53),
    outline = Color(0xFFD9D0C3),
)

private val WidgetDarkColors = darkColorScheme(
    primary = Color(0xFFF3ECE2),
    onPrimary = Color(0xFF1A1613),
    primaryContainer = Color(0xFF342C25),
    onPrimaryContainer = Color(0xFFF5EFE6),
    secondary = Color(0xFFC9BBA9),
    onSecondary = Color(0xFF1A1613),
    secondaryContainer = Color(0xFF2D2721),
    onSecondaryContainer = Color(0xFFEDE5DA),
    tertiary = Color(0xFFC7A88B),
    onTertiary = Color(0xFF1F1812),
    tertiaryContainer = Color(0xFF3A2E23),
    onTertiaryContainer = Color(0xFFF2E3D3),
    background = Color(0xFF191613),
    onBackground = Color(0xFFF3ECE2),
    surface = Color(0xFF221D19),
    onSurface = Color(0xFFF3ECE2),
    surfaceVariant = Color(0xFF29241F),
    onSurfaceVariant = Color(0xFFBBAFA2),
    outline = Color(0xFF3D342C),
)

internal val FitFolioWidgetColorProviders = ColorProviders(
    light = WidgetLightColors,
    dark = WidgetDarkColors,
)

@Composable
internal fun FitFolioWidgetTheme(content: @Composable () -> Unit) {
    GlanceTheme(colors = FitFolioWidgetColorProviders, content = content)
}

internal enum class WidgetSizeBucket {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

internal fun resolveWidgetSizeBucket(size: DpSize): WidgetSizeBucket = when {
    size.width < 220.dp -> WidgetSizeBucket.COMPACT
    size.height < 200.dp -> WidgetSizeBucket.MEDIUM
    else -> WidgetSizeBucket.EXPANDED
}

/**
 * Responsive Jetpack Glance 1.2.0 Material 3 home-screen widget displaying today's planned or
 * weather-filtered outfit with Prev/Next look cycling, persistent Occasion Lane cycling, and
 * 1-tap Wore It logging backed by [PreferencesGlanceStateDefinition].
 */
class FitFolioWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, MEDIUM_SIZE, EXPANDED_SIZE),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        WidgetRefreshHelper.refreshIfUnpopulated(context, id)

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val openAppAction = launchIntent?.let { actionStartActivity(it) }

        provideContent {
            val prefs = currentState<Preferences>()
            val payload = WidgetStateCodec.read(prefs)
            val active = payload.activeOutfit()
            val widgetSize = LocalSize.current
            val bucket = resolveWidgetSizeBucket(widgetSize)

            val thumbnails: Map<String, Bitmap> = remember(active?.tupleKey(), bucket) {
                if (active != null && bucket == WidgetSizeBucket.EXPANDED) {
                    buildMap {
                        active.pieces().forEach { piece ->
                            if (piece.cutoutFileName.isNotBlank()) {
                                WidgetRefreshHelper.decodeSafeCutoutThumbnail(context, piece.cutoutFileName)
                                    ?.let { bmp -> put(piece.id, bmp) }
                            }
                        }
                    }
                } else {
                    emptyMap()
                }
            }

            FitFolioWidgetTheme {
                FitFolioWidgetContent(
                    payload = payload,
                    thumbnails = thumbnails,
                    openAppModifier = if (openAppAction != null) {
                        GlanceModifier.clickable(openAppAction)
                    } else {
                        GlanceModifier
                    },
                    widgetSize = widgetSize,
                    openAppAction = openAppAction,
                )
            }
        }
    }

    internal companion object {
        val COMPACT_SIZE = DpSize(140.dp, 120.dp)
        val MEDIUM_SIZE = DpSize(260.dp, 120.dp)
        val EXPANDED_SIZE = DpSize(260.dp, 240.dp)
    }
}

@Composable
internal fun FitFolioWidgetContent(
    payload: WidgetStatePayload,
    thumbnails: Map<String, Bitmap>,
    openAppModifier: GlanceModifier = GlanceModifier,
    widgetSize: DpSize = LocalSize.current,
    openAppAction: Action? = null,
) {
    val bucket = resolveWidgetSizeBucket(widgetSize)
    val outerCorner = if (bucket == WidgetSizeBucket.COMPACT) 18.dp else 20.dp

    // 1dp hairline outline shell in warm parchment/espresso editorial tones.
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.outline)
            .cornerRadius(outerCorner)
            .padding(1.dp),
    ) {
        when (bucket) {
            WidgetSizeBucket.COMPACT -> CompactWidgetBody(
                payload = payload,
                openAppModifier = openAppModifier,
                openAppAction = openAppAction,
                innerCorner = 17.dp,
            )
            WidgetSizeBucket.MEDIUM -> MediumWidgetBody(
                payload = payload,
                openAppModifier = openAppModifier,
                openAppAction = openAppAction,
                innerCorner = 19.dp,
            )
            WidgetSizeBucket.EXPANDED -> ExpandedWidgetBody(
                payload = payload,
                thumbnails = thumbnails,
                openAppModifier = openAppModifier,
                openAppAction = openAppAction,
                innerCorner = 19.dp,
            )
        }
    }
}

@Composable
private fun CompactWidgetBody(
    payload: WidgetStatePayload,
    openAppModifier: GlanceModifier,
    openAppAction: Action?,
    innerCorner: Dp,
) {
    val active = payload.activeOutfit()
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(innerCorner)
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatWeatherLine(payload),
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight().then(openAppModifier),
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
            LaneCyclerPill(lane = payload.selectedLane, compact = true)
        }

        Spacer(modifier = GlanceModifier.height(4.dp))

        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight()
                .then(openAppModifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (active == null) {
                Text(
                    text = "Tap lane or open FitFolio",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 2,
                )
            } else {
                if (active.isPlanned) {
                    PlannedBadge(compact = true)
                    Spacer(modifier = GlanceModifier.height(2.dp))
                }
                Text(
                    text = active.displayTitle(),
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = if (active.isPlanned) 1 else 2,
                )
                val subText = payload.statusBanner
                    ?: if (!active.isPlanned) "${active.scoreRounded}% match" else null
                if (subText != null) {
                    Text(
                        text = subText,
                        style = TextStyle(
                            color = if (payload.statusBanner != null) {
                                GlanceTheme.colors.tertiary
                            } else {
                                GlanceTheme.colors.onSurfaceVariant
                            },
                            fontSize = 9.sp,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(4.dp))

        if (active != null) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    text = "Wore",
                    onClick = woreItActionFor(active),
                    style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = GlanceTheme.colors.primary,
                        contentColor = GlanceTheme.colors.onPrimary,
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.height(30.dp).defaultWeight(),
                )
                if (payload.picks.size > 1) {
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    Button(
                        text = "Next",
                        onClick = actionRunCallback<CycleNextOutfitActionCallback>(),
                        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = GlanceTheme.colors.secondaryContainer,
                            contentColor = GlanceTheme.colors.onSecondaryContainer,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.height(30.dp),
                    )
                }
            }
        } else if (openAppAction != null) {
            OpenAppButton(
                label = "Open",
                openAppAction = openAppAction,
                height = 30.dp,
                fontSizeSp = 10f,
            )
        }
    }
}

@Composable
private fun MediumWidgetBody(
    payload: WidgetStatePayload,
    openAppModifier: GlanceModifier,
    openAppAction: Action?,
    innerCorner: Dp,
) {
    val active = payload.activeOutfit()
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(innerCorner)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Today · ${formatWeatherLine(payload)}",
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight().then(openAppModifier),
            )
            if (active?.isPlanned == true) {
                Spacer(modifier = GlanceModifier.width(4.dp))
                PlannedBadge(compact = true)
            }
            Spacer(modifier = GlanceModifier.width(6.dp))
            LaneCyclerPill(lane = payload.selectedLane, compact = false)
        }

        Spacer(modifier = GlanceModifier.height(4.dp))

        if (active == null) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .background(GlanceTheme.colors.surfaceVariant)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .then(openAppModifier),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = "No ${payload.selectedLane.displayName} picks ready. Tap lane or open FitFolio.",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 2,
                )
            }
            Spacer(modifier = GlanceModifier.height(4.dp))
            if (openAppAction != null) {
                OpenAppButton(
                    label = "Open FitFolio",
                    openAppAction = openAppAction,
                    height = 32.dp,
                    fontSizeSp = 11f,
                )
            }
        } else {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .then(openAppModifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = active.displayTitle(),
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = payload.statusBanner ?: active.piecesSummary(),
                        style = TextStyle(
                            color = if (payload.statusBanner != null) {
                                GlanceTheme.colors.tertiary
                            } else {
                                GlanceTheme.colors.onSurfaceVariant
                            },
                            fontSize = 10.sp,
                        ),
                        maxLines = 1,
                    )
                }
                Spacer(modifier = GlanceModifier.width(6.dp))
                Box(
                    modifier = GlanceModifier
                        .background(GlanceTheme.colors.primaryContainer)
                        .cornerRadius(10.dp)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${payload.normalizedIndex() + 1}/${payload.picks.size}",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(4.dp))

            WidgetPrevNextWoreRow(active = active, buttonHeight = 32.dp)
        }
    }
}

@Composable
private fun ExpandedWidgetBody(
    payload: WidgetStatePayload,
    thumbnails: Map<String, Bitmap>,
    openAppModifier: GlanceModifier,
    openAppAction: Action?,
    innerCorner: Dp,
) {
    val active = payload.activeOutfit()
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(innerCorner)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight().then(openAppModifier)) {
                Text(
                    text = "FitFolio · ${formatWeatherLine(payload)}",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
            Spacer(modifier = GlanceModifier.width(6.dp))
            Box(
                modifier = GlanceModifier
                    .background(GlanceTheme.colors.outline)
                    .cornerRadius(12.dp)
                    .padding(1.dp)
                    .let { mod ->
                        if (openAppAction != null) mod.clickable(openAppAction) else mod.then(openAppModifier)
                    },
            ) {
                Box(
                    modifier = GlanceModifier
                        .background(GlanceTheme.colors.primaryContainer)
                        .cornerRadius(11.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Open FitFolio",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LaneCyclerPill(lane = payload.selectedLane, compact = false)
            Spacer(modifier = GlanceModifier.width(6.dp))
            if (active?.isPlanned == true) {
                PlannedBadge(compact = false)
            } else if (active != null) {
                Box(
                    modifier = GlanceModifier
                        .background(GlanceTheme.colors.primaryContainer)
                        .cornerRadius(10.dp)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "${active.scoreRounded}% Match",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }
            Spacer(modifier = GlanceModifier.defaultWeight())
            if (active != null) {
                Text(
                    text = "${payload.normalizedIndex() + 1}/${payload.picks.size}",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        if (active == null) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .background(GlanceTheme.colors.outline)
                    .cornerRadius(14.dp)
                    .padding(1.dp)
                    .then(openAppModifier),
            ) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(GlanceTheme.colors.surfaceVariant)
                        .cornerRadius(13.dp)
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No ${payload.selectedLane.displayName} outfits ready.\nTap lane above or open FitFolio.",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 12.sp,
                        ),
                        maxLines = 3,
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(6.dp))

            if (openAppAction != null) {
                OpenAppButton(
                    label = "Open FitFolio",
                    openAppAction = openAppAction,
                    height = 34.dp,
                    fontSizeSp = 11f,
                )
            }
        } else {
            val pieces = active.pieces()
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .background(GlanceTheme.colors.outline)
                    .cornerRadius(14.dp)
                    .padding(1.dp),
            ) {
                Row(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(GlanceTheme.colors.surfaceVariant)
                        .cornerRadius(13.dp)
                        .padding(6.dp)
                        .then(openAppModifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    pieces.forEachIndexed { idx, piece ->
                        if (idx > 0) {
                            Spacer(modifier = GlanceModifier.width(4.dp))
                        }
                        WidgetPieceTile(
                            piece = piece,
                            bitmap = thumbnails[piece.id],
                            modifier = GlanceModifier.defaultWeight(),
                        )
                    }
                }
            }

            Spacer(modifier = GlanceModifier.height(5.dp))

            Column(modifier = GlanceModifier.fillMaxWidth().then(openAppModifier)) {
                Text(
                    text = active.displayTitle(),
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = payload.statusBanner ?: active.displayRationale(),
                    style = TextStyle(
                        color = if (payload.statusBanner != null) {
                            GlanceTheme.colors.tertiary
                        } else {
                            GlanceTheme.colors.onSurfaceVariant
                        },
                        fontSize = 10.sp,
                    ),
                    maxLines = 2,
                )
            }

            Spacer(modifier = GlanceModifier.height(6.dp))

            WidgetPrevNextWoreRow(active = active, buttonHeight = 34.dp)
        }
    }
}

@Composable
private fun LaneCyclerPill(
    lane: OccasionLane,
    compact: Boolean,
) {
    val label = if (compact) shortLaneLabel(lane) else lane.displayName
    Box(
        modifier = GlanceModifier
            .background(GlanceTheme.colors.outline)
            .cornerRadius(12.dp)
            .padding(1.dp)
            .clickable(actionRunCallback<CycleLaneActionCallback>()),
    ) {
        Box(
            modifier = GlanceModifier
                .background(GlanceTheme.colors.secondaryContainer)
                .cornerRadius(11.dp)
                .padding(
                    horizontal = if (compact) 6.dp else 8.dp,
                    vertical = if (compact) 2.dp else 3.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = TextStyle(
                    color = GlanceTheme.colors.onSecondaryContainer,
                    fontSize = if (compact) 9.sp else 10.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PlannedBadge(compact: Boolean) {
    Box(
        modifier = GlanceModifier
            .background(GlanceTheme.colors.tertiaryContainer)
            .cornerRadius(10.dp)
            .padding(
                horizontal = if (compact) 5.dp else 7.dp,
                vertical = if (compact) 2.dp else 3.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (compact) "Planned" else "Planned Today",
            style = TextStyle(
                color = GlanceTheme.colors.onTertiaryContainer,
                fontSize = if (compact) 9.sp else 10.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun WidgetPieceTile(
    piece: WidgetGarmentSummary,
    bitmap: Bitmap?,
    modifier: GlanceModifier = GlanceModifier,
) {
    Column(
        modifier = modifier
            .background(GlanceTheme.colors.surface)
            .cornerRadius(10.dp)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (bitmap != null) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = piece.name,
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier.size(40.dp),
            )
        } else {
            Box(
                modifier = GlanceModifier
                    .size(40.dp)
                    .background(GlanceTheme.colors.primaryContainer)
                    .cornerRadius(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = WidgetRefreshHelper.slotShortLabel(piece.slot),
                    style = TextStyle(
                        color = GlanceTheme.colors.onPrimaryContainer,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }
        Spacer(modifier = GlanceModifier.height(3.dp))
        Text(
            text = piece.name,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 10.sp,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun WidgetPrevNextWoreRow(
    active: WidgetOutfitSummary,
    buttonHeight: Dp,
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            text = "Prev",
            onClick = actionRunCallback<CyclePrevOutfitActionCallback>(),
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = GlanceTheme.colors.secondaryContainer,
                contentColor = GlanceTheme.colors.onSecondaryContainer,
            ),
            maxLines = 1,
            modifier = GlanceModifier.height(buttonHeight).defaultWeight(),
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        Button(
            text = "Next",
            onClick = actionRunCallback<CycleNextOutfitActionCallback>(),
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = GlanceTheme.colors.secondaryContainer,
                contentColor = GlanceTheme.colors.onSecondaryContainer,
            ),
            maxLines = 1,
            modifier = GlanceModifier.height(buttonHeight).defaultWeight(),
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        Button(
            text = "Wore",
            onClick = woreItActionFor(active),
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = GlanceTheme.colors.primary,
                contentColor = GlanceTheme.colors.onPrimary,
            ),
            maxLines = 1,
            modifier = GlanceModifier.height(buttonHeight).defaultWeight(),
        )
    }
}

@Composable
private fun OpenAppButton(
    label: String,
    openAppAction: Action,
    height: Dp,
    fontSizeSp: Float,
) {
    Button(
        text = label,
        onClick = openAppAction,
        style = TextStyle(fontSize = fontSizeSp.sp, fontWeight = FontWeight.Bold),
        colors = ButtonDefaults.buttonColors(
            backgroundColor = GlanceTheme.colors.primary,
            contentColor = GlanceTheme.colors.onPrimary,
        ),
        maxLines = 1,
        modifier = GlanceModifier.height(height).fillMaxWidth(),
    )
}

private fun woreItActionFor(active: WidgetOutfitSummary): Action =
    actionRunCallback<WoreItActionCallback>(
        parameters = actionParametersOf(
            WoreItActionCallback.PARAM_TOP_ID to (active.top?.id ?: ""),
            WoreItActionCallback.PARAM_BOTTOM_ID to (active.bottom?.id ?: ""),
            WoreItActionCallback.PARAM_ONE_PIECE_ID to (active.onePiece?.id ?: ""),
            WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            WoreItActionCallback.PARAM_LAYER_ID to (active.layer?.id ?: ""),
            WoreItActionCallback.PARAM_ACCESSORY_ID to (active.accessory?.id ?: ""),
        ),
    )

internal fun formatWeatherLine(payload: WidgetStatePayload): String {
    val weatherCondition = if (payload.isRainy) "Rain" else "Dry"
    return "${payload.tempCRounded}°C · $weatherCondition"
}

internal fun shortLaneLabel(lane: OccasionLane): String = when (lane) {
    OccasionLane.GYM -> "Gym"
    OccasionLane.REGULAR -> "Regular"
    OccasionLane.COLLEGE -> "College"
    OccasionLane.OUTING -> "Outing"
    OccasionLane.DATE -> "Dates"
}
