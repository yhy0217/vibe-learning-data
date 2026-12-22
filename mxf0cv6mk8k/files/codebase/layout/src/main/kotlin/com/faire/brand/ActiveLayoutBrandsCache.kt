package com.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandQueries
import com.faire.persistence.Transactor
import com.faire.proto.layout.LayoutBrand
import com.github.benmanes.caffeine.cache.LoadingCache
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.BRAND_CORE)
class ActiveLayoutBrandsCache @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    caffeineProvider: CaffeineProvider,
) {
    private val activeLayoutBrandsCache: LoadingCache<Token<BRAND>, LayoutBrand> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofHours(24),
            cacheName = "ActiveLayoutBrandsCache.activeLayoutBrandsCache",
            valueTypeLiteral = object : TypeLiteral<LayoutBrand>() {},
            batchLoadFunction = ::loadLayoutBrands,
            maximumSize = 100_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.BRAND_CORE,
        )

    fun getLayoutBrands(brandTokens: Set<Token<BRAND>>, useBestEffort: Boolean = false): Map<Token<BRAND>, LayoutBrand> {
        return if (useBestEffort) {
            activeLayoutBrandsCache.getAllPresent(brandTokens)
        } else {
            activeLayoutBrandsCache.getAll(brandTokens)
        }
    }

    private fun loadLayoutBrands(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, LayoutBrand> {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrands = BrandQueries.findByTokens(session, brandTokens)
            wireAdapter.toWire(dbBrands)
                .associateBy { it.token!!.toToken() }
        }
    }
}
