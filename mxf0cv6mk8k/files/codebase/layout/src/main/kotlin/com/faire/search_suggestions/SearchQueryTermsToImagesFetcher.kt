package com.faire.search_suggestions

import com.faire.core.cache.CacheCompression
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.cache.WireCache
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.selectProductPrimaryImage
import com.faire.proto.data.Image
import com.faire.search.SearchProductsClient
import com.faire.search.client.utils.RequestPaginationData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import kotlin.collections.flatten

@Singleton
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchQueryTermsToImagesFetcher @Inject constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    private val searchProductsClient: SearchProductsClient,
    private val wireCache: WireCache,
) {
    private val personalizedProductsRetrievalCache = redisOnlyCacheProvider
        .getRedisCache<String, List<Image>>(
            expireMillis = Duration.ofDays(7).toMillis(),
            cacheName = "SearchQueryTermToImagesCache",
            valueTypeLiteral = typeLiteral<List<Image>>(),
            compression = CacheCompression.Prefer(CacheCompressionFormatId.LZ4),
            productArea = ProductArea.SEARCH_SUGGESTIONS,
        )

    fun get(queries: List<String>): Map<String, List<Image>> {
        val cachedImages = personalizedProductsRetrievalCache.mget(queries).asSequence()
            .mapNotNull { (query, images) ->
                images?.let { query to it }
            }.toMap()
        if (cachedImages.size == queries.size) {
            return cachedImages
        }

        val nonCachedQueryToProductTokens = queries.filterNot { cachedImages.containsKey(it) }
            .asSequence()
            .associateWith { query ->
                searchProductsClient.fetchProducts(
                    query = query,
                    paginationData = RequestPaginationData(
                        pageNumber = 1,
                        pageSize = 2,
                    ),
                ).productTokens
            }
            .toMap()

        val productImages = wireCache.getProductsByTokens(nonCachedQueryToProductTokens.values.flatten())
            .mapValues { it.value.selectProductPrimaryImage() }

        val results = queries.associateWith { query ->
            cachedImages[query]
                ?: nonCachedQueryToProductTokens[query]?.mapNotNull { productImages[it] }
                ?: listOf()
        }
        personalizedProductsRetrievalCache.set(results)
        return results
    }
}
