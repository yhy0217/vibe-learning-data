package com.faire.layout.ranking.brandpagebrandcarousel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.ranking.BrandPageBrandCarouselCandidateScorer
import com.faire.ranking.RankingBrand
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.CandidateScoringModelFactory
import com.faire.search.ranking.model.ScoreMapModel
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeBrandPageBrandCarouselCandidateScorerFactory @Inject constructor() :
    CandidateScoringModelFactory<BrandPageBrandCarouselRankingContext, RankingBrand> {
    var scores = mapOf<Token<BRAND>, Double>()

    override fun createFromContext(context: BrandPageBrandCarouselRankingContext): CandidateScoringModel<RankingBrand> {
        return context.candidateScorer
            ?: BrandPageBrandCarouselCandidateScorer(
                ScoreMapModel(
                    candidateToToken = { it.token },
                    candidateScores = scores,
                    defaultScore = 0.0,
                    modelName = "testBrandPageBrandCarouselModel",
                ),
                scoringBatchSize = 100,
            )
    }
}
