package com.faire.layout.ranking.systems.brandbased.brandpagebrandcarousel

import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.ranking.BrandPageBrandCarouselCandidateScorerFactory
import com.faire.ranking.RankingBrand
import com.faire.search.ranking.model.CandidateScoringModelFactory
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingContext
import com.google.inject.TypeLiteral

object BrandPageBrandCarouselRankingModule : KAbstractModule() {
    override fun configure() {
        bind(object : TypeLiteral<CandidateScoringModelFactory<BrandPageBrandCarouselRankingContext, RankingBrand>>() {})
            .to(BrandPageBrandCarouselCandidateScorerFactory::class.java)
    }
}
