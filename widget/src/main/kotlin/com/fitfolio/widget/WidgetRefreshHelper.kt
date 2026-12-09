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
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun wardrobeRepository(): WardrobeRepository
}

/**
 * Pure-Kotlin widget refresh helper that prioritizes today's scheduled [PlannedOutfit] before
 * computing weather-filtered top picks for the persisted [OccasionLane], with zero vision models loaded.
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

    /**
     * Formats [nowEpochMs] as ISO-8601 `yyyy-MM-dd` in [Locale.US] with [timeZone]
     * matching [PlannedOutfit.dateIso].
     */
    internal fun formatTodayIso(
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val calendar = Calendar.getInstance(timeZone).apply { timeInMillis = nowEpochMs }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH),
        )
    }

    suspend fun computePayload(
        repository: WardrobeRepository,
        nowEpochMs: Long = System.currentTimeMillis(),
        scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
        statusBanner: String? = null,
        selectedLane: OccasionLane? = null,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): WidgetStatePayload {
        val todayIso = formatTodayIso(nowEpochMs, timeZone)
        val planned = repository.getPlannedOutfit(todayIso)

        val garments = repository.getAllGarments(nowEpochMs).filterNot { it.isDraft }
        val weather = repository.getWeather() ?: WeatherContext()
        val tempCRounded = weather.tempC.roundToInt().coerceIn(-30, 55)
        val isRainy = weather.precipProb > 50.0
        val initialLane = selectedLane ?: planned?.lane ?: defaultLaneForTime(nowEpochMs, timeZone)

        if (garments.isEmpty()) {
            return WidgetStatePayload(
                picks = emptyList(),
                selectedIndex = 0,
                statusBanner = statusBanner,
                tempCRounded = tempCRounded,
                isRainy = isRainy,
                lane = initialLane,
                selectedLane = initialLane,
                isPlannedForToday = false,
                updatedAtEpochMs = nowEpochMs,
            )
        }

        val edges = repository.getAllPairEdges()
        val profiles = repository.getColorProfiles()
        val totalWears = repository.getTotalWoreCount()
        val tasteModel = repository.getUserTasteModel()

        val baseContext = ScoringContext.fromProfiles(
            lane = initialLane,
            weather = weather,
            nowEpochMs = nowEpochMs,
            profiles = profiles,
            pairEdges = edges,
            totalLoggedWears = totalWears,
            banditState = tasteModel,
        )

        // Prioritize today's PlannedOutfit on initial/default load or when selectedLane matches planned.lane.
        val shouldPromotePlanned = planned != null && (selectedLane == null || selectedLane == planned.lane)
        val plannedSummary = if (shouldPromotePlanned && planned != null) {
            resolvePlannedOutfitSummary(
                planned = planned,
                garments = garments,
                weather = weather,
                nowEpochMs = nowEpochMs,
                scoringEngine = scoringEngine,
                baseContext = baseContext,
            )
        } else {
            null
        }

        var chosenLane = initialLane
        var candidates: List<OutfitCandidate> = emptyList()
        if (selectedLane != null) {
            val result = scoringEngine.generateOutfits(
                garments = garments,
                context = baseContext.copy(lane = selectedLane),
                topK = WidgetStateCodec.MAX_CACHED_PICKS,
                diverse = true,
            )
            candidates = result.outfits
        } else {
            val orderedLanes = buildList {
                add(initialLane)
                if (plannedSummary == null) {
                    laneFallbackOrder.filterNotTo(this) { it == initialLane }
                }
            }
            for (lane in orderedLanes) {
                val result = scoringEngine.generateOutfits(
                    garments = garments,
                    context = baseContext.copy(lane = lane),
                    topK = WidgetStateCodec.MAX_CACHED_PICKS,
                    diverse = true,
                )
                if (result.outfits.isNotEmpty()) {
                    chosenLane = lane
                    candidates = result.outfits
                    break
                }
            }
        }

        val generatedSummaries = candidates.map { candidate ->
            WidgetOutfitSummary.fromCandidate(
                candidate = candidate,
                lane = chosenLane,
                weather = weather,
            )
        }
        val combinedPicks = if (plannedSummary != null) {
            val plannedKey = plannedSummary.tupleKey()
            (listOf(plannedSummary) + generatedSummaries.filterNot { it.tupleKey() == plannedKey })
                .take(WidgetStateCodec.MAX_CACHED_PICKS)
        } else {
            generatedSummaries.take(WidgetStateCodec.MAX_CACHED_PICKS)
        }
        val effectiveSelectedLane = selectedLane ?: chosenLane

        return WidgetStatePayload(
            picks = combinedPicks,
            selectedIndex = 0,
            statusBanner = statusBanner,
            tempCRounded = tempCRounded,
            isRainy = isRainy,
            lane = chosenLane,
            selectedLane = effectiveSelectedLane,
            isPlannedForToday = plannedSummary != null,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    private fun resolvePlannedOutfitSummary(
        planned: PlannedOutfit,
        garments: List<Garment>,
        weather: WeatherContext,
        nowEpochMs: Long,
        scoringEngine: OutfitScoringEngine,
        baseContext: ScoringContext,
    ): WidgetOutfitSummary? {
        val byId = garments.associateBy { it.id }
        val footwear = byId[planned.footwearId]
            ?.takeIf { it.slot == GarmentSlot.FOOTWEAR && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
            ?: return null
        val layer = if (planned.layerId != null) {
            byId[planned.layerId]
                ?.takeIf { it.slot == GarmentSlot.LAYER && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
                ?: return null
        } else {
            null
        }
        val accessories = ArrayList<Garment>(planned.accessoryIds.size)
        for (accId in planned.accessoryIds) {
            val acc = byId[accId]
                ?.takeIf { it.slot == GarmentSlot.ACCESSORY && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
                ?: return null
            accessories.add(acc)
        }
        val primaryAccessory = accessories.firstOrNull()
        val plannedContext = baseContext.copy(lane = planned.lane)

        val candidate = if (planned.onePieceId != null) {
            if (planned.topId != null || planned.bottomId != null) return null
            val onePiece = byId[planned.onePieceId]
                ?.takeIf { it.slot == GarmentSlot.ONE_PIECE && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
                ?: return null
            scoringEngine.scoreOnePieceOutfit(
                onePiece = onePiece,
                footwear = footwear,
                layer = layer,
                accessory = primaryAccessory,
                context = plannedContext,
                closetForDiagnosis = garments,
            )
        } else {
            val top = planned.topId?.let { byId[it] }
                ?.takeIf { it.slot == GarmentSlot.TOP && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
                ?: return null
            val bottom = planned.bottomId?.let { byId[it] }
                ?.takeIf { it.slot == GarmentSlot.BOTTOM && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
                ?: return null
            scoringEngine.scoreOutfit(
                top = top,
                bottom = bottom,
                footwear = footwear,
                layer = layer,
                accessory = primaryAccessory,
                context = plannedContext,
                closetForDiagnosis = garments,
            )
        }

        return WidgetOutfitSummary.fromCandidate(
            candidate = candidate,
            lane = planned.lane,
            weather = weather,
            isPlanned = true,
            plannedNotes = planned.notes,
        )
    }

    internal suspend fun readPersistedLane(
        context: Context,
        glanceId: GlanceId,
        gateway: WidgetStateGateway = GlanceWidgetStateGateway,
    ): OccasionLane? {
        val prefs = gateway.readPreferences(context, glanceId) ?: return null
        if (!prefs.contains(WidgetStateCodec.KEY_STATE_JSON)) return null
        return WidgetStateCodec.read(prefs).selectedLane
    }

    suspend fun refreshIfUnpopulated(
        context: Context,
        glanceId: GlanceId,
        nowEpochMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ) {
        val existingPrefs = runCatching {
            getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
        }.getOrNull()
        val current = existingPrefs?.let { WidgetStateCodec.read(it) }
        if (current != null && current.updatedAtEpochMs > 0L) return

        val persistedLane = if (existingPrefs?.contains(WidgetStateCodec.KEY_STATE_JSON) == true) {
            current?.selectedLane
        } else {
            null
        }
        val repo = obtainRepository(context) ?: return
        val fresh = computePayload(
            repository = repo,
            nowEpochMs = nowEpochMs,
            selectedLane = persistedLane,
            timeZone = timeZone,
        )
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                WidgetStateCodec.write(this, fresh)
            }
        }
    }

    suspend fun refresh(
        context: Context,
        glanceId: GlanceId,
        repository: WardrobeRepository,
        nowEpochMs: Long = System.currentTimeMillis(),
        statusBanner: String? = null,
        selectedLane: OccasionLane? = null,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): WidgetStatePayload = refreshGlanceId(
        context = context,
        glanceId = glanceId,
        repository = repository,
        nowEpochMs = nowEpochMs,
        statusBanner = statusBanner,
        selectedLane = selectedLane,
        timeZone = timeZone,
    )

    suspend fun refreshGlanceId(
        context: Context,
        glanceId: GlanceId,
        repository: WardrobeRepository,
        nowEpochMs: Long = System.currentTimeMillis(),
        statusBanner: String? = null,
        selectedLane: OccasionLane? = null,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): WidgetStatePayload = refreshGlanceIdInternal(
        context = context,
        glanceId = glanceId,
        repository = repository,
        gateway = GlanceWidgetStateGateway,
        nowEpochMs = nowEpochMs,
        statusBanner = statusBanner,
        selectedLane = selectedLane,
        timeZone = timeZone,
    )

    internal suspend fun refreshGlanceIdInternal(
        context: Context,
        glanceId: GlanceId,
        repository: WardrobeRepository,
        gateway: WidgetStateGateway,
        nowEpochMs: Long = System.currentTimeMillis(),
        statusBanner: String? = null,
        selectedLane: OccasionLane? = null,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): WidgetStatePayload {
        val effectiveLane = selectedLane ?: readPersistedLane(context, glanceId, gateway)
        val fresh = computePayload(
            repository = repository,
            nowEpochMs = nowEpochMs,
            statusBanner = statusBanner,
            selectedLane = effectiveLane,
            timeZone = timeZone,
        )
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, fresh)
        }
        gateway.notifyWidgetUpdated(context, glanceId)
        return fresh
    }

    suspend fun refreshAllWidgets(
        context: Context,
        repository: WardrobeRepository,
        nowEpochMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Int {
        val manager = GlanceAppWidgetManager(context)
        val glanceIds = manager.getGlanceIds(FitFolioWidget::class.java)
        if (glanceIds.isEmpty()) return 0

        val cachedByLane = HashMap<OccasionLane?, WidgetStatePayload>()
        for (glanceId in glanceIds) {
            val persistedLane = readPersistedLane(context, glanceId)
            val fresh = cachedByLane.getOrPut(persistedLane) {
                computePayload(
                    repository = repository,
                    nowEpochMs = nowEpochMs,
                    selectedLane = persistedLane,
                    timeZone = timeZone,
                )
            }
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

    internal fun defaultLaneForTime(
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): OccasionLane {
        val calendar = Calendar.getInstance(timeZone).apply { timeInMillis = nowEpochMs }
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
