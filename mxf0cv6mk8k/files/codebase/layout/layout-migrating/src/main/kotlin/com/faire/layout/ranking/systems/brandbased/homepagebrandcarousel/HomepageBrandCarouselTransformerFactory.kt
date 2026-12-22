package com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel

import com.faire.ranking.RankingBrand
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import com.faire.search.ranking.model.transform.CandidateSetTransformerFactory
import com.faire.search.ranking.model.transform.IdentityCandidateSetTransformer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class HomepageBrandCarouselTransformerFactory @Inject constructor() :
    CandidateSetTransformerFactory<HomepageBrandCarouselRankingContext, RankingBrand> {
    override fun createFromContext(context: HomepageBrandCarouselRankingContext): CandidateSetTransformer<RankingBrand> {
        return context.candidateSetTransformer ?: IdentityCandidateSetTransformer()
    }
}
