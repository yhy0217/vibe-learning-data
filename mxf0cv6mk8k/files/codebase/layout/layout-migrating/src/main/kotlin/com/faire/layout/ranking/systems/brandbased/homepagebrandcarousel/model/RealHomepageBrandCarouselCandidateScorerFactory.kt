package com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.model

import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.HomepageBrandCarouselRankingContext
import com.faire.ranking.RankingBrand
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.ScoreMapModel
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Factory to create [CandidateScoringModel] for [HomepageBrandCarouselRankingContext].
 */
@Singleton
class RealHomepageBrandCarouselCandidateScorerFactory @Inject constructor() :
    HomepageBrandCarouselCandidateScorerFactory {
    override fun createFromContext(context: HomepageBrandCarouselRankingContext): CandidateScoringModel<RankingBrand> {
        return context.candidateScorer ?: ScoreMapModel.orderPreservingModel(
            { it.token },
            context.getFeaturesContext().brands.mapIndexed { index, brand -> brand to index }.toMap(),
        )
    }
}
