package com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.model

import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.HomepageBrandCarouselRankingContext
import com.faire.ranking.RankingBrand
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.CandidateScoringModelFactory

/**
 * Factory to create [CandidateScoringModel] for [HomepageBrandCarouselRankingContext].
 */
interface HomepageBrandCarouselCandidateScorerFactory :
    CandidateScoringModelFactory<HomepageBrandCarouselRankingContext, RankingBrand>
