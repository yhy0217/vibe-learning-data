package com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel

import com.faire.ranking.RankingCategory
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import com.faire.search.ranking.model.transform.CandidateSetTransformerFactory
import com.faire.search.ranking.model.transform.IdentityCandidateSetTransformer
import jakarta.inject.Inject

internal class HomepageCategoryCarouselTransformerFactory @Inject constructor() :
    CandidateSetTransformerFactory<HomepageCategoryCarouselRankingContext, RankingCategory> {
    override fun createFromContext(
        context: HomepageCategoryCarouselRankingContext,
    ): CandidateSetTransformer<RankingCategory> {
        return context.candidateSetTransformer ?: IdentityCandidateSetTransformer()
    }
}
