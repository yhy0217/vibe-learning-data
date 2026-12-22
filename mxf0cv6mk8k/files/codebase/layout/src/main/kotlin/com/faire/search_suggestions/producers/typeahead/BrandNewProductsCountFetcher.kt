package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbProductTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import com.google.inject.TypeLiteral
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.SEARCH_SUGGESTIONS)

/**
 * Fetches the count of new products per brand within a fixed 30-day window.
 */
@Singleton
internal class BrandNewProductsCountFetcher @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val fixedCutoffCache: LoadingCacheClient<Token<BRAND>, Long> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "BrandNewProductsCountFetcher.newProductsCounts.fixed30d",
            expireAfter = FIXED_CUTOFF_CACHE_TTL,
            valueTypeLiteral = object : TypeLiteral<Long>() {},
            loader = ::loadNewProductsCountsFixedCutoff,
            cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.SEARCH_SUGGESTIONS,
        )

    @YawnProjection
    internal data class BrandProductCount(
        val brandToken: Token<BRAND>,
        val productCount: Long,
    )

    /**
     * Returns the count of new products per brand using a fixed 30-day cutoff.
     * Cached by brand token only since the cutoff is the same for all requests within a day.
     */
    @Trace
    fun getNewProductsCountsFixed30Days(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Long> {
        if (brandTokens.isEmpty()) {
            return mapOf()
        }

        return try {
            val cached = fixedCutoffCache.getAll(brandTokens)

            cached.entries
                .filter { it.value > 0 }
                .associate { (brandToken, count) -> brandToken to count }
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to fetch brand new products counts (fixed cutoff)",
                mapOf("brandCount" to brandTokens.size),
            )
            mapOf()
        }
    }

    private fun loadNewProductsCountsFixedCutoff(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Long> {
        val cutoff = clock.currentDateTime().minusDays(NEW_PRODUCTS_INTERVAL_DAYS)
        val results = queryNewProductsCounts(brandTokens.toList(), cutoff)
            .associate { it.brandToken to it.productCount }

        return brandTokens.associateWith { results[it] ?: 0L }
    }

    private fun queryNewProductsCounts(
        brandTokens: List<Token<BRAND>>,
        cutoff: DateTime,
    ): List<BrandProductCount> {
        return brandTokens.chunked(QUERY_BATCH_SIZE) { chunk ->
            transactor.callReplicaReadOnly { session ->
                session.createYawnProjectedCriteria(DbProductTable) { products ->
                    addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
                    addEq(products.state, Product.State.FOR_SALE)
                    addIn(products.brandToken, chunk)
                    addOr(
                        YawnRestrictions.gt(products.createdAt, cutoff),
                        YawnRestrictions.gt(products.firstPurchasableAt, cutoff),
                    )
                    project(
                        BrandNewProductsCountFetcher_BrandProductCountProjection.create(
                            brandToken = YawnProjections.groupBy(products.brandToken),
                            productCount = YawnProjections.countDistinct(products.token),
                        ),
                    )
                }.list()
            }
        }.flatten()
    }

    companion object {
        const val NEW_PRODUCTS_INTERVAL_DAYS = 30
        private const val QUERY_BATCH_SIZE = 250
        private val FIXED_CUTOFF_CACHE_TTL = Duration.ofHours(6)
    }
}
