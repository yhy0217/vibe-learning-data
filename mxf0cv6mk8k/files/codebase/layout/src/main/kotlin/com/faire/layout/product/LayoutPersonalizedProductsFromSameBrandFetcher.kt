package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheClient
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.fetcher.PersonalizedProductsFromSameBrandFetcher
import com.faire.recommendations.recommenders.product.fetcher.PersonalizedProductsFromSameBrandFetcher.PersonalizedProductsForSameBrandFetcherData
import com.faire.search.MultiTowerSameBrandSimilarProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutPersonalizedProductsFromSameBrandFetcher(
    private val recommenderRetailer: RecommenderRetailer,
    private val brandToken: Token<BRAND>,
    private val requestId: String,
    private val maxResults: Int,
    private val multiTowerSameBrandSimilarProductsClient: MultiTowerSameBrandSimilarProductsClient,
    private val personalizedProductsRetrievalCache:
    CacheClient<PersonalizedProductsRetrievalCacheKey, List<Token<PRODUCT>>>,
) : PersonalizedProductsFromSameBrandFetcher {
    override fun fetchDataSource(sourceName: String): List<Token<PRODUCT>> {
        val cacheKey = PersonalizedProductsRetrievalCacheKey(
            retailerToken = recommenderRetailer.token,
            brandToken = brandToken,
            maxResults = maxResults,
        )
        return personalizedProductsRetrievalCache.get(cacheKey).value
            ?: fetchAndCachePersonalizedProducts(cacheKey, sourceName)
    }

    private fun fetchAndCachePersonalizedProducts(
        cacheKey: PersonalizedProductsRetrievalCacheKey,
        sourceName: String,
    ): List<Token<PRODUCT>> {
        val recommendedProductTokens = multiTowerSameBrandSimilarProductsClient.retrieveMultiTowerSameBrandSimilarProducts(
            retailerToken = recommenderRetailer.token,
            brandToken = brandToken,
            requestId = requestId,
            sourceName = sourceName,
            maxNumResults = maxResults,
        )

        personalizedProductsRetrievalCache.set(cacheKey, recommendedProductTokens)

        return recommendedProductTokens
    }

    @Singleton
    class LayoutPersonalizedProductsFromSameBrandFetcherFactory @Inject internal constructor(
        private val multiTowerSameBrandSimilarProductsClient: MultiTowerSameBrandSimilarProductsClient,
        redisOnlyCacheProvider: RedisOnlyCacheProvider,
    ) : PersonalizedProductsFromSameBrandFetcher.Factory {
        private val personalizedProductsRetrievalCache = redisOnlyCacheProvider
            .getRedisCache<PersonalizedProductsRetrievalCacheKey, List<Token<PRODUCT>>>(
                expireMillis = Duration.ofHours(24).toMillis(),
                cacheName = "RecommendationsPersonalizedProductsFromSameBrandRetrievalCacheV2",
                valueTypeLiteral = typeLiteral<List<Token<PRODUCT>>>(),
                compression = CacheCompression.Prefer(CacheCompressionFormatId.LZ4),
                productArea = ProductArea.PRODUCT_PAGE,
            )

        override fun create(
            retailer: RecommenderRetailer,
            data: PersonalizedProductsForSameBrandFetcherData,
        ): PersonalizedProductsFromSameBrandFetcher {
            return LayoutPersonalizedProductsFromSameBrandFetcher(
                recommenderRetailer = retailer,
                brandToken = data.brandToken,
                requestId = data.requestId,
                maxResults = data.maxResults,
                multiTowerSameBrandSimilarProductsClient = multiTowerSameBrandSimilarProductsClient,
                personalizedProductsRetrievalCache = personalizedProductsRetrievalCache,
            )
        }
    }
}

internal data class PersonalizedProductsRetrievalCacheKey(
    val retailerToken: Token<RETAILER>,
    val brandToken: Token<BRAND>,
    val maxResults: Int,
)
