package com.fitfolio.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.Calendar

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun wardrobeRepository(): WardrobeRepository
}

/**
 * Pure-Kotlin widget refresh helper that computes today's weather-filtered top picks
 * without loading any vision or neural runtime models.
 */
object WidgetRefreshHelper {

    private val laneFallbackOrder = listOf(
        OccasionLane.COLLEGE,
        OccasionLane.REGULAR,
        OccasionLane.OUTING,
        OccasionLane.DATE,
        OccasionLane.GYM,
    )

    internal fun obtainRepository(context: Context): WardrobeRepository? = runCatching {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java,
        ).wardrobeRepository()
    }.getOrNull()

    suspend fun computePayload(
        repository: WardrobeRepository,
        nowEpochMs: Long = System.currentTimeMillis(),
        scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
        statusBanner: String? = null,
    ): WidgetStatePayload {
        val garments = repository.getAllGarments(nowEpochMs).filterNot { it.isDraft }
        val weather = repository.getWeather() ?: WeatherContext()
        val preferredLane = defaultLaneForTime(nowEpochMs)

        if (garments.isEmpty()) {
            return WidgetStatePayload(
                picks = emptyList(),
                selectedIndex = 0,
                statusBanner = statusBanner,
                tempCRounded = weather.tempC.toInt(),
                isRainy = weather.precipProb > 50.0,
                lane = preferredLane,
                updatedAtEpochMs = nowEpochMs,
            )
        }

        val edges = repository.getAllPairEdges()
        val profiles = repository.getColorProfiles()
        val totalWears = repository.getTotalWoreCount()

        val orderedLanes = buildList {
            add(preferredLane)
            laneFallbackOrder.filterNotTo(this) { it == preferredLane }
        }

        var chosenLane = preferredLane
        var candidates = emptyList<com.fitfolio.core.model.OutfitCandidate>()
        for (lane in orderedLanes) {
            val ctx = ScoringContext.fromProfiles(
                lane = lane,
                weather = weather,
                nowEpochMs = nowEpochMs,
                profiles = profiles,
                pairEdges = edges,
                totalLoggedWears = totalWears,
            )
            val result = scoringEngine.generateOutfits(
                garments = garments,
                context = ctx,
                topK = WidgetStateCodec.MAX_CACHED_PICKS,
                diverse = true,
            )
            if (result.outfits.isNotEmpty()) {
                chosenLane = lane
                candidates = result.outfits
                break
            }
        }

        val summaries = candidates.map { candidate ->
            WidgetOutfitSummary.fromCandidate(
                candidate = candidate,
                lane = chosenLane,
                weather = weather,
            )
        }
        return WidgetStatePayload(
            picks = summaries,
            selectedIndex = 0,
            statusBanner = statusBanner,
            tempCRounded = weather.tempC.toInt(),
            isRainy = weather.precipProb > 50.0,
            lane = chosenLane,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    suspend fun refreshIfUnpopulated(
        context: Context,
        glanceId: GlanceId,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val existingPrefs = runCatching {
            getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
        }.getOrNull()
        val current = existingPrefs?.let { WidgetStateCodec.read(it) }
        if (current != null && current.updatedAtEpochMs > 0L) return

        val repo = obtainRepository(context) ?: return
        val fresh = computePayload(repo, nowEpochMs = nowEpochMs)
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                WidgetStateCodec.write(this, fresh)
            }
        }
    }

    suspend fun refreshGlanceId(
        context: Context,
        glanceId: GlanceId,
        repository: WardrobeRepository,
        nowEpochMs: Long = System.currentTimeMillis(),
        statusBanner: String? = null,
    ): WidgetStatePayload {
        val fresh = computePayload(
            repository = repository,
            nowEpochMs = nowEpochMs,
            statusBanner = statusBanner,
        )
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                WidgetStateCodec.write(this, fresh)
            }
        }
        FitFolioWidget().update(context, glanceId)
        return fresh
    }

    suspend fun refreshAllWidgets(
        context: Context,
        repository: WardrobeRepository,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Int {
        val manager = GlanceAppWidgetManager(context)
        val glanceIds = manager.getGlanceIds(FitFolioWidget::class.java)
        if (glanceIds.isEmpty()) return 0

        val fresh = computePayload(repository = repository, nowEpochMs = nowEpochMs)
        for (glanceId in glanceIds) {
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                prefs.toMutablePreferences().apply {
                    WidgetStateCodec.write(this, fresh)
                }
            }
        }
        FitFolioWidget().updateAll(context)
        return glanceIds.size
    }

    fun decodeSafeCutoutThumbnail(
        context: Context,
        cutoutFileName: String,
        maxDimensionPx: Int = 128,
    ): Bitmap? {
        if (cutoutFileName.isBlank()) return null
        val cutoutsDir = StoragePaths.fromContext(context).cutoutsDir
        val resolved = runCatching {
            CutoutPathValidator.resolveCutoutFile(cutoutsDir, cutoutFileName)
        }.getOrNull()?.takeIf { it.exists() && it.isFile } ?: return null

        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(resolved.absolutePath, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return null

            var sampleSize = 1
            while ((width / sampleSize) > maxDimensionPx * 2 || (height / sampleSize) > maxDimensionPx * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(resolved.absolutePath, decodeOpts)
        }.getOrNull()
    }

    internal fun defaultLaneForTime(nowEpochMs: Long): OccasionLane {
        val calendar = Calendar.getInstance().apply { timeInMillis = nowEpochMs }
        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val isWeekday = dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY
        return when {
            isWeekday && hour < 17 -> OccasionLane.COLLEGE
            !isWeekday && hour >= 17 -> OccasionLane.OUTING
            else -> OccasionLane.REGULAR
        }
    }

    internal fun slotShortLabel(slot: GarmentSlot): String = when (slot) {
        GarmentSlot.TOP -> "Top"
        GarmentSlot.LAYER -> "Layer"
        GarmentSlot.BOTTOM -> "Bottom"
        GarmentSlot.FOOTWEAR -> "Shoes"
        GarmentSlot.ONE_PIECE -> "One-Piece"
        GarmentSlot.ACCESSORY -> "Accessory"
    }
}
