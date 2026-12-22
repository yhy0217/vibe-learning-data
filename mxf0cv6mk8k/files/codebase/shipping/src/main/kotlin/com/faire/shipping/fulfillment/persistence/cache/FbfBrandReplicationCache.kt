package com.faire.shipping.fulfillment.persistence.cache

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val CACHE_NAME = "FbfBrandReplicationCache.cache"
private val CACHE_TTL: Duration = Duration.ofMinutes(10)

/**
 * Caches whether a brand has linked fulfillment credentials so shipping's product replica
 * consumers can drop non-FBF catalog events before touching CRDB.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class FbfBrandReplicationCache @Inject internal constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    private val cache = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = CACHE_NAME,
        expireAfter = CACHE_TTL,
        valueTypeLiteral = object : TypeLiteral<Boolean>() {},
        loader = ::batchLoad,
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.FULFILLED_BY_FAIRE,
    )

    fun filterFbfBrands(brandTokens: Collection<Token<BRAND>>): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()

        return cache.getAll(brandTokens.toSet())
            .filterValues { it }
            .keys
    }

    fun invalidate(brandToken: Token<BRAND>): Boolean = cache.delete(brandToken)

    private fun batchLoad(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        val fbfBrandTokens = transactor.callPrimaryReadOnly { session ->
            FulfillmentCredentialsQueries.findLinkedBrandTokens(
                session = session,
                brandTokens = brandTokens,
            )
        }
        return brandTokens.associateWith { it in fbfBrandTokens }
    }
}
