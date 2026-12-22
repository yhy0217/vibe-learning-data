package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingProduct
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.activity.UserInteractionLog
import com.faire.search.ranking.RankingContextMetaData
import com.faire.search.ranking.RankingContextType
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.systems.RankingSource
import com.faire.search.ranking.systems.productbased.common.ProductBasedFeaturesContext
import com.faire.search.ranking.systems.productbased.common.ProductRankingContext
import com.faire.search.ranking.systems.productbased.common.userinteraction.ProductBasedUserInteractionFeaturesContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class CriticalRestocksFeaturesContext(
    productBrands: Map<RankingProduct, RankingBrand>,
    rankingSessionData: RankingSessionData,
) : ProductBasedFeaturesContext(
    rankingSessionData = rankingSessionData,
    productBrands = productBrands,
)

internal class CriticalRestocksUserInteractionFeaturesContext(
    featuresContext: CriticalRestocksFeaturesContext,
) : ProductBasedUserInteractionFeaturesContext(
    productBasedFeaturesContext = featuresContext,
    userInteractionLog = UserInteractionLog(),
)

/**
 * Scores Critical Restocks candidates the way the Reorder Hub does, so the same DLV2 request shape applies.
 */
internal class CriticalRestocksRankingContext private constructor(
    override val requestId: String,
    featuresContext: CriticalRestocksFeaturesContext,
    userInteractionFeaturesContext: CriticalRestocksUserInteractionFeaturesContext,
) : ProductRankingContext<CriticalRestocksFeaturesContext, CriticalRestocksUserInteractionFeaturesContext>(
    sourceName = RankingSource.REORDER_HUB.toString(),
    productBasedFeaturesContext = featuresContext,
    userInteractionContext = userInteractionFeaturesContext,
    requestId = requestId,
) {
    override fun toMetaData(rankedCandidates: List<RankingProduct>): RankingContextMetaData = RankingContextMetaData(
        sourceName = getSource(),
        contextType = RankingContextType.REORDER_HUB.name,
        retailerToken = getFeaturesContext().rankingSessionData.retailerToken,
        productTokens = rankedCandidates.map { it.token },
        retrievalSourceRanks = rankedCandidates.map { it.retrievalSourceRank },
    )

    @Singleton
    class Factory @Inject internal constructor(
        private val rankingSessionDataFetcher: RankingSessionDataFetcher,
    ) {
        fun create(
            requestId: String,
            products: List<RankingProduct>,
            retailer: LayoutRetailer,
            brands: Map<Token<BRAND>, LayoutBrand>,
        ): CriticalRestocksRankingContext {
            val featuresContext = CriticalRestocksFeaturesContext(
                productBrands = products
                    .mapNotNull { product ->
                        brands[product.brandToken]?.let { product to RankingBrand.fromLayoutBrand(it) }
                    }
                    .toMap(),
                rankingSessionData = rankingSessionDataFetcher.get(
                    RankingSessionData.RankingSessionDataRetailer.fromLayoutRetailer(retailer),
                ),
            )
            return CriticalRestocksRankingContext(
                requestId = requestId,
                featuresContext = featuresContext,
                userInteractionFeaturesContext = CriticalRestocksUserInteractionFeaturesContext(featuresContext),
            )
        }
    }
}
