package com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel

import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.ranking.ConsolidatedBrandRankersModule
import com.faire.layout.ranking.RealTimeBrandRanker
import com.faire.layout.ranking.RealTimeCandidateRanker
import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.model.HomepageBrandCarouselCandidateScorerFactory
import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.model.RealHomepageBrandCarouselCandidateScorerFactory
import com.faire.ranking.RankingBrand

object RealHomepageBrandCarouselRankingModule : KAbstractModule() {
    override fun configure() {
        bind<HomepageBrandCarouselCandidateScorerFactory>().to<RealHomepageBrandCarouselCandidateScorerFactory>()

        bindTypeLiteral<RealTimeCandidateRanker<RankingBrand>>().to<RealTimeBrandRanker>()
        install(ConsolidatedBrandRankersModule)
    }
}
