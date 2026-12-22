package com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.model

import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.HomepageCategoryCarouselRankingContext
import com.faire.ranking.RankingCategory
import com.faire.search.ranking.model.CandidateScoringModel
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Factory to create [CandidateScoringModel] for [HomepageCategoryCarouselRankingContext].
 */
@Singleton
internal class RealHomepageCategoryCarouselCandidateScorerFactory @Inject constructor() :
    HomepageCategoryCarouselCandidateScorerFactory {
    override fun createFromContext(
        context: HomepageCategoryCarouselRankingContext,
    ): CandidateScoringModel<RankingCategory> {
        return context.candidateScorer
            ?: CategoryScoreMapModel.orderPreservingModel(
                { it.pathIdentifier },
                context.getFeaturesContext().categories.mapIndexed { index, category -> category to index }.toMap(),
            )
    }
}
