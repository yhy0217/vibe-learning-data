package com.faire.layout.browse.utils

import com.faire.browse.algotorial.AlgotorialConfigFetcher
import com.faire.browse.algotorial.structures.AlgotorialComponent
import com.faire.browse.algotorial.structures.ComponentConfiguration
import com.faire.browse.algotorial.structures.configurations.AlgotorialSearchConfiguration.RecommendationConfig
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.GenericRecommenderDataSourceFetcher
import com.faire.recommendations.GenericRecommenderRankerApplier
import com.faire.recommendations.RecommendationConfiguration
import com.faire.recommendations.RecommenderAudience
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.brand.fetcher.FestiveBrandFetcher
import com.faire.recommendations.recommenders.brand.ranker_applier.EmbeddingBrandRankerApplier
import com.faire.recommendations.recommenders.category.GiftCategoryRecommendationDataFetcher
import com.faire.recommendations.recommenders.flash_sales.FlashAndWarehouseSaleFetcher
import com.faire.recommendations.recommenders.product.fetcher.RecentlyViewedProductFetcher
import com.faire.recommendations.recommenders.search_terms.BrowseSearchTermDataFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FILE_PATH =
    "backend/backend-layout/src/main/kotlin/com/faire/layout/browse/utils/BrowseConfigFetcher.kt"

/**
 * Fetches browse configuration.
 */
@Singleton
@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
class BrowseConfigFetcher @Inject internal constructor(
    private val algotorialConfigFetcher: AlgotorialConfigFetcher,
    private val festiveBrandFetcherFactory: FestiveBrandFetcher.Factory,
    private val flashAndWarehouseSaleFetcherFactory: FlashAndWarehouseSaleFetcher.Factory,
    private val browseSearchTermDataFetcherFactory: BrowseSearchTermDataFetcher.Factory,
    private val recentlyViewedProductFetcherFactory: RecentlyViewedProductFetcher.Factory,
    private val giftCategoryRecommendationDataFetcherFactory: GiftCategoryRecommendationDataFetcher.Factory,
    private val embeddingBrandRankerApplierFactory: EmbeddingBrandRankerApplier.Factory,
) {
    fun getComponentConfig(
        retailerToken: Token<RETAILER>?,
        browseIdentifier: String?,
        componentIdentifier: String,
    ): ComponentConfiguration? {
        if (browseIdentifier == null) return null

        return getAlgotorialComponent(
            retailerToken = retailerToken,
            browseIdentifier = browseIdentifier,
            componentIdentifier = componentIdentifier,
        )?.componentConfiguration
    }

    fun <T> getRecommendation(
        audience: RecommenderAudience,
        browseIdentifier: String?,
        componentIdentifier: String,
        genericRecommenderFactory: GenericRecommender.Factory<T>,
    ): List<T>? {
        val retailerToken = (audience as? RecommenderRetailer)?.token
        val recommendationConfig = getRecommendationConfig(
            retailerToken = retailerToken,
            browseIdentifier = browseIdentifier,
            componentIdentifier = componentIdentifier,
        ) ?: return null

        val fetchers = recommendationConfig.fetcherData.mapNotNull { fetcherData ->
            when (fetcherData) {
                is FestiveBrandFetcher.FestiveBrandFetcherData ->
                    festiveBrandFetcherFactory.create(audience = audience, data = fetcherData)

                is BrowseSearchTermDataFetcher.BrowseSearchTermFetcherData ->
                    browseSearchTermDataFetcherFactory.create(audience = Unit, data = fetcherData)

                is RecentlyViewedProductFetcher.RecentlyViewedProductFetcherData ->
                    (audience as? RecommenderRetailer)?.let {
                        recentlyViewedProductFetcherFactory.create(audience = it, data = fetcherData)
                    }

                is FlashAndWarehouseSaleFetcher.FlashAndWarehouseSaleFetcherData ->
                    (audience as? RecommenderRetailer)?.let {
                        flashAndWarehouseSaleFetcherFactory.create(audience = it, data = fetcherData)
                    }

                is GiftCategoryRecommendationDataFetcher.GiftCategoryRecommendationFetcherData ->
                    giftCategoryRecommendationDataFetcherFactory.create(audience = Unit, data = fetcherData)

                else -> throw IllegalArgumentException(
                    "Unsupported fetcher data type: ${fetcherData::class.simpleName}, please add this fetcher to $FILE_PATH",
                )
            }
        }.filterIsInstance<GenericRecommenderDataSourceFetcher<*, T>>()

        val takeResults = recommendationConfig.takeResults

        val rankers = recommendationConfig.rankerData.mapNotNull { rankerData ->
            when (rankerData) {
                is EmbeddingBrandRankerApplier.EmbeddingBrandRankerApplierData ->
                    (audience as? RecommenderRetailer)?.let {
                        embeddingBrandRankerApplierFactory.create(audience = it, data = rankerData)
                    }

                else -> throw IllegalArgumentException(
                    "Unsupported ranker type: ${rankerData::class.simpleName}, please add this ranker to $FILE_PATH",
                )
            }
        }

        val retailer = audience as? RecommenderRetailer
        return genericRecommenderFactory.create(retailer = retailer, sourceName = componentIdentifier)
            .getFromDataSources(fetchers, maxEntitiesFromEachDataSourceType = null)
            .rankWith(rankers.filterIsInstance<GenericRecommenderRankerApplier<*, T>>())
            .takeResults(minResult = takeResults.minResults, maxResult = takeResults.maxResults)
    }

    fun getBrowsePageTemplate(
        retailerToken: Token<RETAILER>?,
        browseIdentifier: String?,
    ): List<String>? {
        if (browseIdentifier == null) return null

        val config = algotorialConfigFetcher.get(retailerToken, browseIdentifier)
        if (config.algotorialTemplatingEnabled != true) return null

        return config.algotorialComponents.map { it.recommenderClassName }
    }

    private fun getRecommendationConfig(
        retailerToken: Token<RETAILER>?,
        browseIdentifier: String?,
        componentIdentifier: String,
    ): RecommendationConfiguration<*, out Any?>? {
        if (browseIdentifier == null) return null

        return getAlgotorialComponent(
            retailerToken = retailerToken,
            browseIdentifier = browseIdentifier,
            componentIdentifier = componentIdentifier,
        )?.algotorialSearchConfiguration
            .takeIf { it is RecommendationConfig<*> }
            ?.let { it as RecommendationConfig<*> }
            ?.config
    }

    private fun getAlgotorialComponent(
        retailerToken: Token<RETAILER>?,
        browseIdentifier: String?,
        componentIdentifier: String,
    ): AlgotorialComponent? {
        if (browseIdentifier == null) return null

        return algotorialConfigFetcher.get(retailerToken, browseIdentifier)
            .algotorialComponents.firstOrNull { it.recommenderClassName == componentIdentifier }
    }
}
