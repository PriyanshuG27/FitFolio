package com.fitfolio.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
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
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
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

private val WidgetLightColors = lightColorScheme(
    primary = Color(0xFF1F1B17),
    onPrimary = Color(0xFFFAF7F2),
    primaryContainer = Color(0xFFEBE4DA),
    onPrimaryContainer = Color(0xFF1F1B17),
    secondary = Color(0xFF8C6F56),
    onSecondary = Color(0xFFFDFBF8),
    secondaryContainer = Color(0xFFEDE6DC),
    onSecondaryContainer = Color(0xFF28221C),
    background = Color(0xFFF7F3EE),
    onBackground = Color(0xFF1B1815),
    surface = Color(0xFFFDFBF8),
    onSurface = Color(0xFF1B1815),
    surfaceVariant = Color(0xFFEFEAE2),
    onSurfaceVariant = Color(0xFF645C53),
)

private val WidgetDarkColors = darkColorScheme(
    primary = Color(0xFFF3ECE2),
    onPrimary = Color(0xFF1A1613),
    primaryContainer = Color(0xFF342C25),
    onPrimaryContainer = Color(0xFFF5EFE6),
    secondary = Color(0xFFC7A88B),
    onSecondary = Color(0xFF281C12),
    secondaryContainer = Color(0xFF2D2721),
    onSecondaryContainer = Color(0xFFEDE5DA),
    background = Color(0xFF191613),
    onBackground = Color(0xFFF3ECE2),
    surface = Color(0xFF221D19),
    onSurface = Color(0xFFF3ECE2),
    surfaceVariant = Color(0xFF29241F),
    onSurfaceVariant = Color(0xFFBBAFA2),
)

internal val FitFolioWidgetColorProviders = ColorProviders(
    light = WidgetLightColors,
    dark = WidgetDarkColors,
)

/**
 * Jetpack Glance 1.2.0 Material 3 home-screen widget showing today's top weather-filtered outfit
 * with 1-tap Shuffle and Wore It actions backed by [PreferencesGlanceStateDefinition].
 */
class FitFolioWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        WidgetRefreshHelper.refreshIfUnpopulated(context, id)

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)

        provideContent {
            val prefs = currentState<Preferences>()
            val payload = WidgetStateCodec.read(prefs)
            val active = payload.activeOutfit()

            val thumbnails: Map<String, Bitmap> = if (active != null) {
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

            GlanceTheme(colors = FitFolioWidgetColorProviders) {
                FitFolioWidgetContent(
                    payload = payload,
                    thumbnails = thumbnails,
                    openAppModifier = if (launchIntent != null) {
                        GlanceModifier.clickable(actionStartActivity(launchIntent))
                    } else {
                        GlanceModifier
                    },
                )
            }
        }
    }
}

@Composable
internal fun FitFolioWidgetContent(
    payload: WidgetStatePayload,
    thumbnails: Map<String, Bitmap>,
    openAppModifier: GlanceModifier = GlanceModifier,
) {
    val active = payload.activeOutfit()
    val weatherText = buildString {
        append("${payload.tempCRounded}°C")
        append(if (payload.isRainy) " • Rain" else " • Dry")
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(20.dp)
            .padding(12.dp),
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .then(openAppModifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = "FitFolio • ${payload.lane.displayName}",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = weatherText,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 1,
                )
            }
            if (active != null) {
                Box(
                    modifier = GlanceModifier
                        .background(GlanceTheme.colors.primaryContainer)
                        .cornerRadius(12.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "${active.scoreRounded} Match",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        if (active == null) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .background(GlanceTheme.colors.surfaceVariant)
                    .cornerRadius(14.dp)
                    .padding(10.dp)
                    .then(openAppModifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Open FitFolio to add garments or refresh picks.",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    ),
                    maxLines = 2,
                )
            }
        } else {
            val pieces = active.pieces()
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pieces.forEachIndexed { idx, piece ->
                    if (idx > 0) {
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                    WidgetPieceTile(
                        piece = piece,
                        bitmap = thumbnails[piece.id],
                        modifier = GlanceModifier.defaultWeight(),
                    )
                }
            }

            if (payload.statusBanner != null) {
                Spacer(modifier = GlanceModifier.height(4.dp))
                Text(
                    text = payload.statusBanner,
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }

            Spacer(modifier = GlanceModifier.height(8.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    text = if (payload.picks.size > 1) {
                        "Shuffle (${payload.normalizedIndex() + 1}/${payload.picks.size})"
                    } else {
                        "Shuffle"
                    },
                    onClick = actionRunCallback<ShuffleOutfitActionCallback>(),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = GlanceTheme.colors.secondaryContainer,
                        contentColor = GlanceTheme.colors.onSecondaryContainer,
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Spacer(modifier = GlanceModifier.width(8.dp))
                Button(
                    text = "Wore It",
                    onClick = actionRunCallback<WoreItActionCallback>(
                        parameters = actionParametersOf(
                            WoreItActionCallback.PARAM_TOP_ID to (active.top?.id ?: ""),
                            WoreItActionCallback.PARAM_BOTTOM_ID to (active.bottom?.id ?: ""),
                            WoreItActionCallback.PARAM_ONE_PIECE_ID to (active.onePiece?.id ?: ""),
                            WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                            WoreItActionCallback.PARAM_LAYER_ID to (active.layer?.id ?: ""),
                            WoreItActionCallback.PARAM_ACCESSORY_ID to (active.accessory?.id ?: ""),
                        ),
                    ),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = GlanceTheme.colors.primary,
                        contentColor = GlanceTheme.colors.onPrimary,
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
        }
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
            .background(GlanceTheme.colors.surfaceVariant)
            .cornerRadius(10.dp)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (bitmap != null) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = piece.name,
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier.size(44.dp),
            )
        } else {
            Box(
                modifier = GlanceModifier
                    .size(44.dp)
                    .background(GlanceTheme.colors.primaryContainer)
                    .cornerRadius(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = WidgetRefreshHelper.slotShortLabel(piece.slot),
                    style = TextStyle(
                        color = GlanceTheme.colors.onPrimaryContainer,
                        fontSize = 10.sp,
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
