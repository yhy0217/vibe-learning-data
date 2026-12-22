package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import com.faire.proto.data.RpcProduct as RpcProductProto

private val CACHE_EXPIRY = Duration.ofHours(2)
/**
 * This limits the number of products we store in the Home Feed cache.
 * This is so that even if we rank many more, we don't inadvertently overload
 * Layout Redis cluster.
 */
private const val MAX_HOME_FEED_PRODUCTS_IN_CACHE = 1500

/**
 * V2 cache for storing home feed products for retailers. Stores full ProductForEnrichment objects
 * (including impression IDs) instead of just tokens.
 *
 * This cache is part of a double-write pattern: writes go to both V1 and V2 caches,
 * but reads currently only come from V1. Future work will add dark-read validation
 * to compare V1 and V2 before switching reads to V2.
 *
 * The cache is keyed by session token and stores a list of ProductForEnrichment objects along with
 * optional retrieval and ranking debug information.
 * Entries in the cache expire after 2 hours.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class HomeFeedRpcProductCache @Inject internal constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val homeFeedRpcProductCache = redisOnlyCacheProvider.getRedisCache<String, HomeFeedRpcProductCachedResults>(
        cacheName = "HomeFeedProductCache.homeFeedRpcProductCache",
        expireMillis = CACHE_EXPIRY.toMillis(),
        valueTypeLiteral = object : TypeLiteral<HomeFeedRpcProductCachedResults>() {},
        compression = CacheCompression.Prefer(CacheCompressionFormatId.LZ4),
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
    )

    fun storeHomeFeedProducts(
        cachedResults: HomeFeedRpcProductCachedResults,
        sessionToken: String,
    ) {
        homeFeedRpcProductCache.set(sessionToken, cachedResults)
    }

    fun buildCachedResultsFromSearchResponse(
        rpcProducts: List<RpcProductProto>,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        requestId: String,
        postSlottingCandidateSetId: String?,
    ): HomeFeedRpcProductCachedResults {
        return HomeFeedRpcProductCachedResults(
            rpcProducts = rpcProducts.take(MAX_HOME_FEED_PRODUCTS_IN_CACHE).map { ProductForEnrichment.fromProto(it) },
            retrievalAndRankingDebugInfo = retrievalAndRankingDebugInfo,
            requestId = requestId,
            postSlottingCandidateSetId = postSlottingCandidateSetId,
        )
    }

    fun buildCachedResultsFromFallbackTokens(
        fallbackTokensByImpressionId: Map<String, Token<PRODUCT>>,
        requestId: String,
    ): HomeFeedRpcProductCachedResults {
        val fallbackProducts = fallbackTokensByImpressionId.map { (impressionId, token) ->
            ProductForEnrichment(
                token = token,
                promotedBy = listOf(),
                isPromoted = false,
                impressionId = impressionId,
            )
        }
        return HomeFeedRpcProductCachedResults(
            rpcProducts = fallbackProducts,
            retrievalAndRankingDebugInfo = null,
            requestId = requestId,
        )
    }

    fun getHomeFeedProducts(
        sessionToken: String,
    ): HomeFeedRpcProductCachedResults? {
        return homeFeedRpcProductCache.get(sessionToken).value
    }

    data class HomeFeedRpcProductCachedResults(
        val rpcProducts: List<ProductForEnrichment>,
        val retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        val requestId: String,
        val postSlottingCandidateSetId: String? = null,
    )
}
