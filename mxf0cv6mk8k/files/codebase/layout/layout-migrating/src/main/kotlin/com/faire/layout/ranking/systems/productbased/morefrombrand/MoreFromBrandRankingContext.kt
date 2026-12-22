package com.faire.layout.ranking.systems.productbased.morefrombrand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.layout.ranking.fromLayoutProduct
import com.faire.layout.ranking.systems.productbased.morefrombrand.features.MoreFromBrandFeaturesContext
import com.faire.layout.ranking.systems.productbased.morefrombrand.features.MoreFromBrandNUXFeaturesContext
import com.faire.layout.ranking.systems.productbased.morefrombrand.features.MoreFromBrandUserInteractionFeaturesContext
import com.faire.product.ProductPriceProvider
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingProduct
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.activity.UserInteractionLog
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.search.ranking.LastClickedRankingProductProvider
import com.faire.search.ranking.MetaDataDeserializer
import com.faire.search.ranking.RankingContextMetaData
import com.faire.search.ranking.RankingContextType
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.SerializableContext
import com.faire.search.ranking.systems.productbased.common.ProductRankingContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MORE_FROM_BRAND_SOURCE = "more_from_brand"

/**
 * Ranking context specific to a more from brand request
 */
class MoreFromBrandRankingContext private constructor(
    sourceName: String,
    moreFromBrandFeaturesContext: MoreFromBrandFeaturesContext,
    moreFromBrandUserInteractionFeaturesContext: MoreFromBrandUserInteractionFeaturesContext,
    moreFromBrandNUXFeaturesContext: MoreFromBrandNUXFeaturesContext?,
    val retailerToken: Token<RETAILER>?,
    override val requestId: String?,
) : ProductRankingContext<MoreFromBrandFeaturesContext, MoreFromBrandUserInteractionFeaturesContext>(
    requestId = requestId,
    sourceName = sourceName,
    productBasedFeaturesContext = moreFromBrandFeaturesContext,
    userInteractionContext = moreFromBrandUserInteractionFeaturesContext,
    nuxFeaturesContext = moreFromBrandNUXFeaturesContext,
),
    SerializableContext<RankingProduct> {

    override fun toMetaData(rankedCandidates: List<RankingProduct>): RankingContextMetaData {
        val featuresContext = getFeaturesContext()
        return RankingContextMetaData(
            sourceName = getSource(),
            contextType = RankingContextType.MORE_FROM_BRAND.name,
            retailerToken = featuresContext.rankingSessionData.retailerToken,
            currentProductToken = featuresContext.currentProduct.token,
            currentBrandToken = featuresContext.brand.token,
            productTokens = rankedCandidates.map { it.token },
            userVisitId = getUserInteractionFeaturesContext().userInteractionLog.visitId,
        )
    }

    /**
     * Factory for creating [MoreFromBrandRankingContext]
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val userInteractionLogger: UserInteractionLogger,
        private val rankingSessionDataFetcher: RankingSessionDataFetcher,
        private val streamingFeatureStore: StreamingFeatureStore,
        private val lastClickedRankingProductProvider: LastClickedRankingProductProvider,
        private val productPriceProvider: ProductPriceProvider,
    ) : MetaDataDeserializer<MoreFromBrandRankingContext> {
        override fun getRankingContextType(): RankingContextType {
            return RankingContextType.MORE_FROM_BRAND
        }

        fun create(
            products: List<RankingProduct>,
            brand: RankingBrand,
            currentProduct: RankingProduct,
            retailer: LayoutRetailer?,
            userInteractionLog: UserInteractionLog,
            sourceName: String? = null,
            enableNuxFeaturesContext: Boolean = false,
            requestId: String?,
        ): MoreFromBrandRankingContext {
            val rankingSessionDataRetailer = retailer?.let {
                RankingSessionData.RankingSessionDataRetailer.fromLayoutRetailer(it)
            }
            val moreFromBrandFeaturesContext = MoreFromBrandFeaturesContext(
                currentProduct = currentProduct,
                brand = brand,
                products = products,
                rankingSessionData = rankingSessionDataFetcher.get(rankingSessionDataRetailer),
            )

            val moreFromBrandUserInteractionFeaturesContext = MoreFromBrandUserInteractionFeaturesContext(
                moreFromBrandFeaturesContext,
                userInteractionLog,
            )
            val rankingBrands = layoutEntitiesProvider.getLayoutBrandsByToken(products.mapToSet { it.brandToken })
                .mapValues { RankingBrand.fromLayoutBrand(it.value) }

            val nuxFeaturesContext = if (enableNuxFeaturesContext && retailer != null) {
                val lastNuxClickedProduct = lastClickedRankingProductProvider.getForRetailer(retailer.token!!.toToken())
                val lastNuxClickedProductBrand = lastNuxClickedProduct?.let { rankingBrands[it.brandToken] }
                MoreFromBrandNUXFeaturesContext(
                    moreFromBrandFeaturesContext = moreFromBrandFeaturesContext,
                    streamingFeatureStore = streamingFeatureStore,
                    currentProductBrand = lastNuxClickedProductBrand,
                    currentProduct = lastNuxClickedProduct,
                )
            } else {
                null
            }

            return MoreFromBrandRankingContext(
                sourceName ?: MORE_FROM_BRAND_SOURCE,
                moreFromBrandFeaturesContext,
                moreFromBrandUserInteractionFeaturesContext,
                nuxFeaturesContext,
                retailer?.token?.toToken(),
                requestId,
            )
        }

        override fun createFromMetaData(metaData: RankingContextMetaData): MoreFromBrandRankingContext {
            val retailerToken = metaData.retailerToken
            val productTokens = metaData.productTokens
            val currentProductToken = metaData.currentProductToken
            val currentBrandToken = metaData.currentBrandToken

            requireNotNull(productTokens) { "Product tokens is null in MoreFromBrandRankingContext" }
            requireNotNull(currentProductToken) { "Current product token is null in MoreFromBrandRankingContext" }
            requireNotNull(currentBrandToken) { "Current brand token is null in MoreFromBrandRankingContext" }

            val rankingProductsMap = layoutEntitiesProvider.getLayoutProductsByToken(productTokens + currentProductToken)
                .mapValues { RankingProduct.fromLayoutProduct(it.value, productPriceProvider) }

            return create(
                products = productTokens.mapIndexed { index, productToken ->
                    rankingProductsMap[productToken]?.copy(candidateIndex = index)
                }.filterNotNull(),
                brand = RankingBrand.fromLayoutBrand(layoutEntitiesProvider.getLayoutBrand(currentBrandToken)),
                currentProduct = rankingProductsMap.getValue(currentProductToken),
                retailer = retailerToken?.let { layoutEntitiesProvider.getLayoutRetailer(it) },
                userInteractionLog = userInteractionLogger.getUserInteractions(metaData.userVisitId),
                sourceName = metaData.sourceName,
                enableNuxFeaturesContext = false,
                requestId = null,
            )
        }
    }
}
