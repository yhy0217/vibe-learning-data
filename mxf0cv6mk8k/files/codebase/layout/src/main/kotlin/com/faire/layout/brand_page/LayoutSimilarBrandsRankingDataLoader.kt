package com.faire.layout.brand_page

import com.faire.brand.ActiveLayoutBrandsCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.ranking.SimilarBrandsRankingContextFactory
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutSimilarBrandsRankingDataLoader @Inject internal constructor(
    private val activeLayoutBrandsCache: ActiveLayoutBrandsCache,
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
) : SimilarBrandsRankingContextFactory.DataLoader {
    override fun getRankingBrands(brandTokens: Set<Token<BRAND>>): Set<RankingBrand> {
        return activeLayoutBrandsCache.getLayoutBrands(brandTokens).values.mapToSet { RankingBrand.fromLayoutBrand(it) }
    }

    override fun getRankingSessionDataRetailer(
        retailerToken: Token<RETAILER>,
    ): RankingSessionData.RankingSessionDataRetailer? {
        return layoutRetailerProvider.getIfInScope()?.let {
            RankingSessionData.RankingSessionDataRetailer.fromRecommenderRetailer(RecommenderRetailer.fromLayoutRetailer(it))
        }
    }
}
