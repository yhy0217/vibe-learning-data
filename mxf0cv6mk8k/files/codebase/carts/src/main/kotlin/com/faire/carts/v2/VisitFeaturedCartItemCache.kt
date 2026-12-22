package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val CACHE_NAME = "VisitFeaturedCartItem"
private val EXPIRY = Duration.ofHours(4)

@Singleton
@TagProductArea(ProductArea.CART)
internal class VisitFeaturedCartItemCache @Inject constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val cache = redisOnlyCacheProvider.getRedisCache<String, String>(
        cacheName = CACHE_NAME,
        expireMillis = EXPIRY.toMillis(),
        valueTypeLiteral = object : TypeLiteral<String>() {},
        productArea = ProductArea.CART,
    )

    fun get(
        sessionData: SessionData?,
        brandCartTokens: Collection<Token<BRAND_CART>>,
    ): Map<Token<BRAND_CART>, Token<CART_ITEM>> {
        val visitId = retailerVisitId(sessionData) ?: return mapOf()
        if (brandCartTokens.isEmpty()) return mapOf()

        val brandCartTokensByKey = brandCartTokens.associateBy { cacheKey(visitId, it) }
        return cache.mget(brandCartTokensByKey.keys)
            .mapNotNull { (key, cartItemToken) -> cartItemToken?.let { brandCartTokensByKey.getValue(key) to it.toToken<CART_ITEM>() } }
            .toMap()
    }

    fun set(sessionData: SessionData?, cartItemTokenByBrandCart: Map<Token<BRAND_CART>, Token<CART_ITEM>?>) {
        val visitId = retailerVisitId(sessionData) ?: return

        val cartItemTokenIdsByKey = cartItemTokenByBrandCart.entries
            .mapNotNull { (brandCartToken, cartItemToken) -> cartItemToken?.let { cacheKey(visitId, brandCartToken) to it.id } }
            .toMap()
        val removedKeys = cartItemTokenByBrandCart.filterValues { it == null }.keys.map { cacheKey(visitId, it) }
        try {
            if (cartItemTokenIdsByKey.isNotEmpty()) {
                cache.setAsync(cartItemTokenIdsByKey)
            }
            if (removedKeys.isNotEmpty()) {
                cache.deleteAsync(removedKeys)
            }
        } catch (_: Exception) {
        }
    }

    private fun retailerVisitId(sessionData: SessionData?): String? = sessionData?.takeIf { it.isRetailer }?.visitId

    private fun cacheKey(visitId: String, brandCartToken: Token<BRAND_CART>): String = "$visitId:${brandCartToken.id}"
}
