package com.fitfolio.widget

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.fitfolio.core.database.repository.WardrobeRepository
import kotlinx.coroutines.CancellationException
import java.util.TimeZone

internal interface WidgetStateGateway {
    suspend fun readPreferences(context: Context, glanceId: GlanceId): Preferences?
    suspend fun updatePreferences(
        context: Context,
        glanceId: GlanceId,
        transform: (MutablePreferences) -> Unit,
    )
    suspend fun notifyWidgetUpdated(context: Context, glanceId: GlanceId)
}

internal object GlanceWidgetStateGateway : WidgetStateGateway {
    override suspend fun readPreferences(context: Context, glanceId: GlanceId): Preferences? =
        runCatching {
            getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
        }.getOrNull()

    override suspend fun updatePreferences(
        context: Context,
        glanceId: GlanceId,
        transform: (MutablePreferences) -> Unit,
    ) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply(transform)
        }
    }

    override suspend fun notifyWidgetUpdated(context: Context, glanceId: GlanceId) {
        FitFolioWidget().update(context, glanceId)
    }
}

internal suspend fun executeCycleLook(
    context: Context,
    glanceId: GlanceId,
    gateway: WidgetStateGateway,
    repository: WardrobeRepository?,
    forward: Boolean,
    nowEpochMs: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault(),
) {
    val existingPrefs = gateway.readPreferences(context, glanceId)
    val current = existingPrefs?.let { WidgetStateCodec.read(it) }

    if (current != null && (current.picks.size > 1 || (current.picks.size == 1 && current.updatedAtEpochMs > 0L))) {
        val cycled = if (forward) {
            WidgetStateCodec.cycleNext(current)
        } else {
            WidgetStateCodec.cyclePrev(current)
        }
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, cycled)
        }
        gateway.notifyWidgetUpdated(context, glanceId)
        return
    }

    if (repository != null) {
        val persistedLane = if (existingPrefs?.contains(WidgetStateCodec.KEY_STATE_JSON) == true) {
            current?.selectedLane
        } else {
            null
        }
        val refreshed = WidgetRefreshHelper.computePayload(
            repository = repository,
            nowEpochMs = nowEpochMs,
            selectedLane = persistedLane,
            timeZone = timeZone,
        )
        val next = if (refreshed.picks.size > 1) {
            if (forward) WidgetStateCodec.cycleNext(refreshed) else WidgetStateCodec.cyclePrev(refreshed)
        } else {
            refreshed
        }
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, next)
        }
        gateway.notifyWidgetUpdated(context, glanceId)
    }
}

/**
 * 1-tap `Shuffle` ActionCallback cycling diverse top picks forward in DataStore (`PreferencesGlanceStateDefinition`)
 * without launching the app or loading vision models.
 */
class ShuffleOutfitActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        executeShuffle(
            context = context,
            glanceId = glanceId,
            gateway = GlanceWidgetStateGateway,
            repository = WidgetRefreshHelper.obtainRepository(context),
        )
    }

    internal companion object {
        suspend fun executeShuffle(
            context: Context,
            glanceId: GlanceId,
            gateway: WidgetStateGateway,
            repository: WardrobeRepository?,
            nowEpochMs: Long = System.currentTimeMillis(),
        ) {
            executeCycleLook(
                context = context,
                glanceId = glanceId,
                gateway = gateway,
                repository = repository,
                forward = true,
                nowEpochMs = nowEpochMs,
            )
        }
    }
}

/**
 * 1-tap `Next` ActionCallback cycling forward across cached looks (`selectedIndex + 1 mod size`)
 * while preserving the user's persisted [com.fitfolio.core.model.OccasionLane].
 */
class CycleNextOutfitActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        executeCycleNext(
            context = context,
            glanceId = glanceId,
            gateway = GlanceWidgetStateGateway,
            repository = WidgetRefreshHelper.obtainRepository(context),
        )
    }

    internal companion object {
        suspend fun executeCycleNext(
            context: Context,
            glanceId: GlanceId,
            gateway: WidgetStateGateway = GlanceWidgetStateGateway,
            repository: WardrobeRepository? = null,
            nowEpochMs: Long = System.currentTimeMillis(),
        ) {
            executeCycleLook(
                context = context,
                glanceId = glanceId,
                gateway = gateway,
                repository = repository,
                forward = true,
                nowEpochMs = nowEpochMs,
            )
        }
    }
}

/**
 * 1-tap `Prev` ActionCallback cycling backward across cached looks (`(selectedIndex - 1 + size) mod size`)
 * while preserving the user's persisted [com.fitfolio.core.model.OccasionLane].
 */
class CyclePrevOutfitActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        executeCyclePrev(
            context = context,
            glanceId = glanceId,
            gateway = GlanceWidgetStateGateway,
            repository = WidgetRefreshHelper.obtainRepository(context),
        )
    }

    internal companion object {
        suspend fun executeCyclePrev(
            context: Context,
            glanceId: GlanceId,
            gateway: WidgetStateGateway = GlanceWidgetStateGateway,
            repository: WardrobeRepository? = null,
            nowEpochMs: Long = System.currentTimeMillis(),
        ) {
            executeCycleLook(
                context = context,
                glanceId = glanceId,
                gateway = gateway,
                repository = repository,
                forward = false,
                nowEpochMs = nowEpochMs,
            )
        }
    }
}

/**
 * Persistent on-widget Occasion Lane cycler advancing `selectedLane` across [com.fitfolio.core.model.OccasionLane.entries],
 * resetting `selectedIndex` to 0, and immediately refreshing widget picks via [WidgetRefreshHelper] when available.
 */
class CycleLaneActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        executeCycleLane(
            context = context,
            glanceId = glanceId,
            gateway = GlanceWidgetStateGateway,
            repository = WidgetRefreshHelper.obtainRepository(context),
        )
    }

    internal companion object {
        suspend fun executeCycleLane(
            context: Context,
            glanceId: GlanceId,
            gateway: WidgetStateGateway = GlanceWidgetStateGateway,
            repository: WardrobeRepository? = null,
            nowEpochMs: Long = System.currentTimeMillis(),
            timeZone: TimeZone = TimeZone.getDefault(),
        ) {
            val existingPrefs = gateway.readPreferences(context, glanceId)
            val current = existingPrefs?.let { WidgetStateCodec.read(it) } ?: WidgetStatePayload()
            val nextLane = WidgetStateCodec.nextLane(current.selectedLane)

            val nextPayload = if (repository != null) {
                WidgetRefreshHelper.computePayload(
                    repository = repository,
                    nowEpochMs = nowEpochMs,
                    selectedLane = nextLane,
                    timeZone = timeZone,
                )
            } else {
                current.copy(
                    lane = nextLane,
                    selectedLane = nextLane,
                    selectedIndex = 0,
                    statusBanner = null,
                )
            }

            gateway.updatePreferences(context, glanceId) { prefs ->
                WidgetStateCodec.write(prefs, nextPayload)
            }
            gateway.notifyWidgetUpdated(context, glanceId)
        }
    }
}

/**
 * 1-tap `Wore It` ActionCallback executing wear logging (`recordWoreOutfit`), updating `item_pair_graph`
 * & laundry cooldowns, and refreshing widget state without opening the app.
 */
class WoreItActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val repo = WidgetRefreshHelper.obtainRepository(context) ?: return
        executeWoreIt(
            context = context,
            glanceId = glanceId,
            parameters = parameters,
            repository = repo,
            gateway = GlanceWidgetStateGateway,
        )
    }

    internal companion object {
        val PARAM_TOP_ID: ActionParameters.Key<String> = ActionParameters.Key("top_id")
        val PARAM_BOTTOM_ID: ActionParameters.Key<String> = ActionParameters.Key("bottom_id")
        val PARAM_ONE_PIECE_ID: ActionParameters.Key<String> = ActionParameters.Key("one_piece_id")
        val PARAM_FOOTWEAR_ID: ActionParameters.Key<String> = ActionParameters.Key("footwear_id")
        val PARAM_LAYER_ID: ActionParameters.Key<String> = ActionParameters.Key("layer_id")
        val PARAM_ACCESSORY_ID: ActionParameters.Key<String> = ActionParameters.Key("accessory_id")

        private fun resolveAndVerifyRequiredId(
            provided: String?,
            activeId: String,
        ): String? = when {
            provided == null -> activeId
            isValidWidgetGarmentId(provided) && provided == activeId -> provided
            else -> null
        }

        private fun resolveAndVerifyOptionalSlotId(
            provided: String?,
            activeSlotId: String?,
        ): Pair<Boolean, String?> = when {
            provided == null -> true to activeSlotId
            provided.isEmpty() -> (activeSlotId == null) to null
            isValidWidgetGarmentId(provided) && provided == activeSlotId -> true to provided
            else -> false to null
        }

        suspend fun executeWoreIt(
            context: Context,
            glanceId: GlanceId,
            parameters: ActionParameters,
            repository: WardrobeRepository,
            gateway: WidgetStateGateway = GlanceWidgetStateGateway,
            nowEpochMs: Long = System.currentTimeMillis(),
            timeZone: TimeZone = TimeZone.getDefault(),
        ): Boolean {
            val prefs = gateway.readPreferences(context, glanceId) ?: return false
            val payload = WidgetStateCodec.read(prefs)
            val active = payload.activeOutfit() ?: return false

            val isOnePiece = active.onePiece != null && active.top == null && active.bottom == null
            val isTwoPiece = active.onePiece == null && active.top != null && active.bottom != null
            if (!isOnePiece && !isTwoPiece) return false

            val (topValid, topId) = resolveAndVerifyOptionalSlotId(parameters[PARAM_TOP_ID], active.top?.id)
            val (bottomValid, bottomId) = resolveAndVerifyOptionalSlotId(parameters[PARAM_BOTTOM_ID], active.bottom?.id)
            val (onePieceValid, onePieceId) = resolveAndVerifyOptionalSlotId(parameters[PARAM_ONE_PIECE_ID], active.onePiece?.id)
            val footwearId = resolveAndVerifyRequiredId(parameters[PARAM_FOOTWEAR_ID], active.footwear.id)
            val (layerValid, layerId) = resolveAndVerifyOptionalSlotId(parameters[PARAM_LAYER_ID], active.layer?.id)
            val (accessoryValid, accessoryId) = resolveAndVerifyOptionalSlotId(parameters[PARAM_ACCESSORY_ID], active.accessory?.id)
            if (!topValid || !bottomValid || !onePieceValid || footwearId == null || !layerValid || !accessoryValid) {
                return false
            }

            val hasStandard = onePieceId == null && topId != null && bottomId != null
            val hasOnePiece = onePieceId != null && topId == null && bottomId == null
            if (!hasStandard && !hasOnePiece) return false

            val distinctCheck = listOfNotNull(topId, bottomId, onePieceId, footwearId, layerId, accessoryId)
            if (distinctCheck.any { !isValidWidgetGarmentId(it) } || distinctCheck.distinct().size != distinctCheck.size) {
                return false
            }

            val (loggedOk, banner) = try {
                repository.recordWoreOutfit(
                    topId = topId,
                    bottomId = bottomId,
                    onePieceId = onePieceId,
                    footwearId = footwearId,
                    layerId = layerId,
                    accessoryIds = listOfNotNull(accessoryId),
                    lane = active.lane,
                    tempC = active.tempCRounded.toDouble(),
                    ruleScore = active.scoreRounded.toDouble(),
                    neuralScore = null,
                    personalScore = null,
                    nowEpochMs = nowEpochMs,
                )
                true to "Logged outfit! Laundry & taste updated."
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                false to "Refreshed picks from closet."
            }

            val fresh = WidgetRefreshHelper.computePayload(
                repository = repository,
                nowEpochMs = nowEpochMs,
                statusBanner = banner,
                selectedLane = payload.selectedLane,
                timeZone = timeZone,
            )
            gateway.updatePreferences(context, glanceId) { mutablePrefs ->
                WidgetStateCodec.write(mutablePrefs, fresh)
            }
            gateway.notifyWidgetUpdated(context, glanceId)
            return loggedOk
        }
    }
}
