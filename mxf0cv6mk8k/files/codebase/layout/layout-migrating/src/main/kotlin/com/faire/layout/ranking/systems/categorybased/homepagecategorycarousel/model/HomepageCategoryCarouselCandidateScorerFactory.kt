package com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.model

import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.HomepageCategoryCarouselRankingContext
import com.faire.ranking.RankingCategory
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.CandidateScoringModelFactory

/**
 * Factory to create [CandidateScoringModel] for [HomepageCategoryCarouselRankingContext].
 */
interface HomepageCategoryCarouselCandidateScorerFactory :
    CandidateScoringModelFactory<HomepageCategoryCarouselRankingContext, RankingCategory>
