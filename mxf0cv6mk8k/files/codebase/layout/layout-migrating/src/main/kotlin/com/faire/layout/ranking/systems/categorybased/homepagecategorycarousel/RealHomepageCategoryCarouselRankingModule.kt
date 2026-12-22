package com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel

import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.ranking.RealTimeCandidateRanker
import com.faire.layout.ranking.RealTimeCategoryRanker
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.model.HomepageCategoryCarouselCandidateScorerFactory
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.model.RealHomepageCategoryCarouselCandidateScorerFactory
import com.faire.ranking.RankingCategory

object RealHomepageCategoryCarouselRankingModule : KAbstractModule() {
    override fun configure() {
        bind<HomepageCategoryCarouselCandidateScorerFactory>().to<RealHomepageCategoryCarouselCandidateScorerFactory>()

        bindTypeLiteral<RealTimeCandidateRanker<RankingCategory>>().to<RealTimeCategoryRanker>()
    }
}
