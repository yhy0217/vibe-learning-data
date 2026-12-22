package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.orders.brand_orders.BrandOrderStateConstants.PAST_BRAND_CONTACTED_STATES
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.google.inject.TypeLiteral
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.SEARCH_SUGGESTIONS)

private val CACHE_TTL = Duration.ofHours(1)

private const val CACHE_KEY_DELIMITER = "|"

@Singleton
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class RetailerBrandLastOrderFetcher @Inject constructor(
    private val transactor: Transactor,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    @YawnProjection
    internal data class BrandLastOrderDate(
        val brandToken: Token<BRAND>,
        val lastOrderDate: DateTime,
    )

    private val cache: LoadingCacheClient<String, Long> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "RetailerBrandLastOrderFetcher.lastOrderDates",
            expireAfter = CACHE_TTL,
            valueTypeLiteral = object : TypeLiteral<Long>() {},
            loader = ::loadLastOrderDates,
            cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.SEARCH_SUGGESTIONS,
        )

    @Trace
    fun getLastOrderDates(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, DateTime> {
        if (brandTokens.isEmpty()) {
            return mapOf()
        }

        return try {
            val cacheKeys = brandTokens.associateBy { toCacheKey(retailerToken, it) }
            val cached = cache.getAll(cacheKeys.keys)

            cached.entries
                .filter { it.value > 0 }
                .associate { (key, epochMillis) -> cacheKeys.getValue(key) to DateTime(epochMillis) }
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to fetch retailer brand last order dates",
                mapOf(
                    "retailerToken" to retailerToken.id,
                    "brandCount" to brandTokens.size,
                ),
            )
            mapOf()
        }
    }

    private fun loadLastOrderDates(cacheKeys: Set<String>): Map<String, Long> {
        val parsedKeys = cacheKeys.associate { key ->
            val parts = key.split(CACHE_KEY_DELIMITER, limit = 2)
            key to Pair(parts[0].toToken<RETAILER>(), parts[1].toToken<BRAND>())
        }

        // Group by retailer token to batch queries
        val byRetailer = parsedKeys.entries
            .groupBy({ it.value.first }, { it.value.second })

        val results = byRetailer.flatMap { (retailerToken, brandTokens) ->
            queryLastOrderDates(retailerToken, brandTokens.toSet()).map { (brandToken, dateTime) ->
                toCacheKey(retailerToken, brandToken) to dateTime.millis
            }
        }.toMap()

        // Return 0 for brands with no orders so the cache stores a value for every key
        return cacheKeys.associateWith { results[it] ?: 0L }
    }

    private fun queryLastOrderDates(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, DateTime> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
                addEq(brandOrder.retailerToken, retailerToken)
                addIn(brandOrder.brandToken, brandTokens)
                addIn(brandOrder.state, PAST_BRAND_CONTACTED_STATES)
                project(
                    RetailerBrandLastOrderFetcher_BrandLastOrderDateProjection.create(
                        brandToken = YawnProjections.groupBy(brandOrder.brandToken),
                        lastOrderDate = YawnProjections.max(brandOrder.sourceCreatedAt),
                    ),
                )
            }.list()
                .associate { it.brandToken to it.lastOrderDate }
        }
    }

    private fun toCacheKey(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): String =
        "${retailerToken.id}$CACHE_KEY_DELIMITER${brandToken.id}"
}
