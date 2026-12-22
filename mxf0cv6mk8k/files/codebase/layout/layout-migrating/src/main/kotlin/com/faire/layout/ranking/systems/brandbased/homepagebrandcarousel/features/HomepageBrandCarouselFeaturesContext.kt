package com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.features

import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingCategory
import com.faire.ranking.RankingSessionData
import com.faire.search.queryprocessing.QueryProcessResults
import com.faire.search.ranking.systems.brandbased.common.BrandBasedFeaturesContext

/**
 * BrandBased features context for HomepageBrandCarousel
 */
class HomepageBrandCarouselFeaturesContext(
    brands: List<RankingBrand>,
    category: RankingCategory? = null,
    queryProcessResults: QueryProcessResults? = null,
    containerName: String? = null,
    rankingSessionData: RankingSessionData,
) : BrandBasedFeaturesContext(
    rankingSessionData = rankingSessionData,
    brands = brands,
    category = category,
    queryProcessResults = queryProcessResults,
    containerName = containerName,
)
