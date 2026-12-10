package com.fitfolio.di

import com.fitfolio.core.ml.agent.AtelierAgent
import com.fitfolio.core.ml.agent.AtelierCopySanitizer
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairPlan
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairRequest
import com.fitfolio.feature.morningfeed.agent.MorningFeedConstraintRepairProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `:app` DI binding plugging [AtelierAgent] into `:feature:morningfeed`'s extensible
 * `@Multibinds Set<MorningFeedConstraintRepairProvider>` without creating reverse module deps.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class AppAgentModule {

    @Binds
    @IntoSet
    @Singleton
    abstract fun bindAtelierAgentMorningFeedRepairProvider(
        impl: AtelierAgentMorningFeedRepairProvider,
    ): MorningFeedConstraintRepairProvider
}

@Singleton
class AtelierAgentMorningFeedRepairProvider @Inject constructor(
    private val atelierAgent: AtelierAgent,
) : MorningFeedConstraintRepairProvider {

    override val priority: Int = 200

    override suspend fun isAvailable(): Boolean = true

    override suspend fun repairOutfit(request: ConstraintRepairRequest): ConstraintRepairPlan? {
        if (request.prompt.isBlank()) return null
        val result = atelierAgent.repairOutfitWithConstraints(
            query = request.prompt,
            baselineOutfit = request.baseOutfit,
            laneOverride = request.context.lane,
        )
        val proposal = result.proposal ?: return null
        if (proposal.candidateOutfit == null) return null
        return ConstraintRepairPlan(
            proposal = proposal,
            suggestedRule = null,
            parsedLane = result.appliedConstraints.lane,
            summary = AtelierCopySanitizer.sanitizeOrFallback(
                raw = proposal.summary,
                fallback = "Prepared outfit repair proposal awaiting confirmation.",
            ),
            usedExternalAgent = true,
        )
    }
}
