package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class BrandActiveShopifyIntegrationCache @Inject internal constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    private val transactor: Transactor,
) {
    private val cache = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = "BrandActiveShopifyIntegrationCache.cache",
        expireAfter = Duration.ofMinutes(10),
        valueTypeLiteral = object : TypeLiteral<Boolean>() { },
        loader = ::batchLoad,
        cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.BRAND_SHOPIFY_DATA_REPLICATION,
    )

    fun hasActiveShopifyIntegration(brandToken: Token<BRAND>): Boolean = cache.get(brandToken)

    fun invalidate(brandToken: Token<BRAND>): Boolean = cache.delete(brandToken)

    private fun batchLoad(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        val linkedBrandTokens = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findBrandTokensWithActiveBrandAndPosLink(session, brandTokens)
        }
        return brandTokens.associateWith { it in linkedBrandTokens }
    }
}
