package com.faire.carts.filter_sections.cache

import com.faire.carts.persistence.Cursor
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.EncodedCursor
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FilterSection
import com.google.gson.Gson
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
internal class CartFilterSectionsCache @Inject constructor(
    private val gson: Gson,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {

    private val cache = redisOnlyCacheProvider.getRedisCache<String, List<FilterSection>>(
        cacheName = "FilterSectionsCache",
        expireMillis = Duration.ofMinutes(10).toMillis(),
        valueTypeLiteral = object : TypeLiteral<List<FilterSection>>() {},
        productArea = ProductArea.CART,
    )

    fun get(
        cartToken: Token<CART>,
        cursor: String?,
        isOnSaleCartPrioritizationEnabled: Boolean = false,
    ): List<FilterSection>? {
        val paginationId = extractPaginationId(cursor) ?: return null
        val cacheKey = buildCacheKey(cartToken, paginationId, isOnSaleCartPrioritizationEnabled)
        return cache.get(cacheKey).value
    }

    fun set(
        cartToken: Token<CART>,
        cursor: String,
        filterSections: List<FilterSection>,
        isOnSaleCartPrioritizationEnabled: Boolean = false,
    ) {
        val paginationId = extractPaginationId(cursor) ?: return
        val cacheKey = buildCacheKey(cartToken, paginationId, isOnSaleCartPrioritizationEnabled)
        cache.setAsync(cacheKey, filterSections)
    }

    private fun extractPaginationId(cursor: String?): String? {
        if (cursor == null) return null
        return try {
            EncodedCursor(cursor).decode<Cursor>(gson).paginationId
        } catch (e: Exception) {
            null
        }
    }

    private fun buildCacheKey(
        cartToken: Token<CART>,
        paginationId: String,
        isOnSaleCartPrioritizationEnabled: Boolean,
    ): String {
        return "filter_sections:${cartToken.id}:$paginationId:on_sale_prioritization=$isOnSaleCartPrioritizationEnabled"
    }
}
