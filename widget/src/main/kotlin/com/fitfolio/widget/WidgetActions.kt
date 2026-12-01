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

/**
 * 1-tap `Shuffle` ActionCallback cycling diverse top picks in DataStore (`PreferencesGlanceStateDefinition`)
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
            val existingPrefs = gateway.readPreferences(context, glanceId)
            val current = existingPrefs?.let { WidgetStateCodec.read(it) }

            if (current != null && current.picks.size > 1) {
                val cycled = WidgetStateCodec.cycleNext(current)
                gateway.updatePreferences(context, glanceId) { prefs ->
                    WidgetStateCodec.write(prefs, cycled)
                }
                gateway.notifyWidgetUpdated(context, glanceId)
                return
            }

            if (repository != null) {
                val refreshed = WidgetRefreshHelper.computePayload(
                    repository = repository,
                    nowEpochMs = nowEpochMs,
                )
                val next = if (refreshed.picks.size > 1) {
                    WidgetStateCodec.cycleNext(refreshed)
                } else {
                    refreshed
                }
                gateway.updatePreferences(context, glanceId) { prefs ->
                    WidgetStateCodec.write(prefs, next)
                }
                gateway.notifyWidgetUpdated(context, glanceId)
            }
        }
    }
}

/**
 * 1-tap `Wore It` ActionCallback executing wear logging (`recordWoreThis`), updating `item_pair_graph`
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
        val PARAM_FOOTWEAR_ID: ActionParameters.Key<String> = ActionParameters.Key("footwear_id")
        val PARAM_LAYER_ID: ActionParameters.Key<String> = ActionParameters.Key("layer_id")

        private fun resolveAndVerifyRequiredId(
            provided: String?,
            activeId: String,
        ): String? = when {
            provided == null -> activeId
            isValidWidgetGarmentId(provided) && provided == activeId -> provided
            else -> null
        }

        private fun resolveAndVerifyOptionalLayerId(
            provided: String?,
            activeLayerId: String?,
        ): Pair<Boolean, String?> = when {
            provided == null -> true to activeLayerId
            provided.isEmpty() -> (activeLayerId == null) to null
            isValidWidgetGarmentId(provided) && provided == activeLayerId -> true to provided
            else -> false to null
        }

        suspend fun executeWoreIt(
            context: Context,
            glanceId: GlanceId,
            parameters: ActionParameters,
            repository: WardrobeRepository,
            gateway: WidgetStateGateway = GlanceWidgetStateGateway,
            nowEpochMs: Long = System.currentTimeMillis(),
        ): Boolean {
            val prefs = gateway.readPreferences(context, glanceId) ?: return false
            val payload = WidgetStateCodec.read(prefs)
            val active = payload.activeOutfit() ?: return false

            val topId = resolveAndVerifyRequiredId(parameters[PARAM_TOP_ID], active.top.id) ?: return false
            val bottomId = resolveAndVerifyRequiredId(parameters[PARAM_BOTTOM_ID], active.bottom.id) ?: return false
            val footwearId = resolveAndVerifyRequiredId(parameters[PARAM_FOOTWEAR_ID], active.footwear.id) ?: return false
            val (layerValid, layerId) = resolveAndVerifyOptionalLayerId(parameters[PARAM_LAYER_ID], active.layer?.id)
            if (!layerValid) return false

            val distinctCheck = listOfNotNull(topId, bottomId, footwearId, layerId)
            if (distinctCheck.any { !isValidWidgetGarmentId(it) } || distinctCheck.distinct().size != distinctCheck.size) {
                return false
            }

            val (loggedOk, banner) = try {
                repository.recordWoreThis(
                    topId = topId,
                    bottomId = bottomId,
                    footwearId = footwearId,
                    layerId = layerId,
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
            )
            gateway.updatePreferences(context, glanceId) { mutablePrefs ->
                WidgetStateCodec.write(mutablePrefs, fresh)
            }
            gateway.notifyWidgetUpdated(context, glanceId)
            return loggedOk
        }
    }
}
