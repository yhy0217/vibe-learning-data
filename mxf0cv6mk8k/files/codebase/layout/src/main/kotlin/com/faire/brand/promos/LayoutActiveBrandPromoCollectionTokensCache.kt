package com.faire.brand.promos

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandPromoCollectionQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val IN_CLAUSE_CHUNK_SIZE = 2000

/**
 * Collection events invalidate brand membership after replication commits. An in-flight primary load can still
 * read the old membership before that commit and cache it after invalidation; the five-minute TTL bounds that stale entry.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class LayoutActiveBrandPromoCollectionTokensCache @Inject constructor(
    private val transactor: Transactor,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val tokensByBrand = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = "LayoutActiveBrandPromoTokens",
        expireAfter = Duration.ofMinutes(5),
        valueTypeLiteral = typeLiteral<Set<Token<BRAND_PROMO_COLLECTION>>>(),
        loader = ::loadTokensByBrand,
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.BRAND_PROMOS,
    )

    fun getForBrands(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND_PROMO_COLLECTION>> {
        return tokensByBrand.getAll(brandTokens).values.asSequence().flatten().toSet()
    }

    fun invalidateBrands(brandTokens: Collection<Token<BRAND>>) {
        tokensByBrand.deleteAllAsync(brandTokens.distinct()).join()
    }

    private fun loadTokensByBrand(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Set<Token<BRAND_PROMO_COLLECTION>>> {
        val tokens = transactor.callPrimaryReadOnly { session ->
            brandTokens.chunked(IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
                BrandPromoCollectionQueries.findActiveTokensByBrands(session = session, brandTokens = chunk)
            }
        }.groupBy(keySelector = { it.first }, valueTransform = { it.second })
        return brandTokens.associateWith { tokens[it].orEmpty().toSet() }
    }
}
