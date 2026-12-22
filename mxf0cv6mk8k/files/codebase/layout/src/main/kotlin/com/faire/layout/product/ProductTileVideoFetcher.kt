package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullValues
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.ProductVideoQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val CACHE_TTL = Duration.ofHours(6)

/**
 * Resolves the video a product tile should autoplay, from layout's replica of `product_videos`.
 *
 * Callers pass only the products a tile-video decision was already made for, so the keyspace stays far smaller than
 * the catalog. "No video" is cached as a present-but-empty entry rather than a miss, so a product whose video was
 * deleted does not re-query on every request. `ProductVideoEventConsumer` invalidates on replication, making
 * [CACHE_TTL] the backstop for an invalidation that never arrives.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileVideoFetcher @Inject constructor(
    private val transactor: Transactor,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val videosByProductToken = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = "ProductTileVideoFetcher.videosByProductToken",
        expireAfter = CACHE_TTL,
        valueTypeLiteral = typeLiteral<CachedTileVideo>(),
        loader = ::loadVideosByProductToken,
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.PRODUCT_TILE,
    )

    /** Playable urls by product token, omitting products with no video to autoplay. */
    fun getTileVideoUrls(productTokens: Set<Token<PRODUCT>>): Map<Token<PRODUCT>, String> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }

        return videosByProductToken.getAll(productTokens).mapNotNullValues { (_, cached) -> cached.url }
    }

    /** Deleted synchronously: video events are rare, and the next read must not observe the stale entry. */
    fun invalidate(productTokens: Set<Token<PRODUCT>>) {
        for (productToken in productTokens) { videosByProductToken.delete(productToken) }
    }

    private fun loadVideosByProductToken(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, CachedTileVideo> {
        val publishedVideos = transactor.callReplicaReadOnly { session ->
            ProductVideoQueries.findPublishedForProducts(session, productTokens)
        }

        // Rows arrive latest first, so the first one carrying a url is the newest playable video.
        val urlsByProductToken = publishedVideos
            .groupBy { it.productToken }
            .mapValues { (_, videos) -> videos.firstNotNullOfOrNull { it.videoUrl?.takeIf(String::isNotBlank) } }

        return productTokens.associateWith { CachedTileVideo(url = urlsByProductToken[it]) }
    }

    /** A nullable [url] keeps "this product has no tile video" a cache hit instead of an endless miss. */
    internal data class CachedTileVideo(val url: String?)
}
