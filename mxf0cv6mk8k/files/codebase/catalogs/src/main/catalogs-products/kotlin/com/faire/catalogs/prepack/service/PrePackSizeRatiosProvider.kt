package com.faire.catalogs.prepack.service

import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Provides all the pre-pack size ratios that are available for the brand.
 */
@Singleton
@TagProductArea(ProductArea.PREPACKS)
internal class PrePackSizeRatiosProvider @Inject internal constructor(
    private val caffeineProvider: CaffeineProvider,
    private val transactor: Transactor,
) {
    private val prePackSizeRatiosCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(20L),
        cacheName = "PrePackUtils.prePackSizeRatiosCache",
        valueTypeLiteral = object : TypeLiteral<Set<List<Long>>>() {},
        batchLoadFunction = CaffeineProvider.toBatchFunction { brandToken: Token<BRAND> ->
            loadPrePackSizeRatiosForBrand(brandToken)
        },
        maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.PREPACKS,
    )

    fun getPrePackSizeRatiosForBrand(brandToken: Token<BRAND>): Set<List<Long>> {
        return prePackSizeRatiosCache[brandToken]!!
    }

    private fun loadPrePackSizeRatiosForBrand(brandToken: Token<BRAND>): Set<List<Long>> {
        return transactor.callPrimaryReadOnly { session ->
            // We limit to 10 recent prepacks here for performance reasons though the exact quantity is flexible
            ProductCollectionQueries.findRecentPrePacksByBrandToken(session, brandToken, limit = 10).asSequence()
                .map { prePack -> prePack.getItemsSortedBySize().map { it.quantity } }
                .filter { it.isNotEmpty() }
                .toSet()
        }
    }
}
