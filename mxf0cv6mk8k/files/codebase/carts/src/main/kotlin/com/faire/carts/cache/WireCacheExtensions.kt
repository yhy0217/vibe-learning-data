package com.faire.carts.cache

import com.faire.carts.persistence.DbBrand
import com.faire.carts.proto.CartBrandCacheable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireCache

fun WireCache.getBrands(
    brandTokens: Iterable<Token<BRAND>>,
): Map<Token<BRAND>, CartBrandCacheable> {
    return getEntitiesBatchedString(
        cacheName = DbBrand.WIRE_CACHE_NAME,
        entityClass = DbBrand::class.java,
        adapter = CartBrandCacheable.ADAPTER,
        cacheKeys = brandTokens.map { it.id },
    ).mapKeys { it.key.toToken() }
}
