package com.faire.catalogs.brand.persistence.cache

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.brand.api.BrandsCache
import com.faire.catalogs.persistence.replicated.DbCatalogBrandTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getAllChunked
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.tracing.trace
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.github.benmanes.caffeine.cache.LoadingCache
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val LOOKUP_CHUNK_SIZE = 100

/**
 * Implementation of [BrandsCache] that uses Caffeine and Redis caching.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_CORE)
internal class RealBrandsCache @Inject internal constructor(
    private val tracer: Tracer,
    caffeineProvider: CaffeineProvider,
    private val transactor: Transactor,
) : BrandsCache {

    private val brandsCache: LoadingCache<Token<BRAND>, BrandsCache.BrandView> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofDays(7),
            cacheName = "${this::class.simpleName}.brandsCache",
            valueTypeLiteral = typeLiteral<BrandsCache.BrandView>(),
            batchLoadFunction = ::loadBrandViews,
            maximumSize = 100_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.BRAND_CORE,
        )

    override fun getBrandsByTokens(brandTokens: Collection<Token<BRAND>>): Map<Token<BRAND>, BrandsCache.BrandView> {
        return tracer.trace("getBrandsByTokens") { span ->
            span.setTag("tokens_size", brandTokens.size)

            brandsCache.getAllChunked(brandTokens.toSet(), LOOKUP_CHUNK_SIZE).toMap()
        }
    }

    override fun getBrand(brandToken: Token<BRAND>): BrandsCache.BrandView {
        val brandView = getBrandsByTokens(listOf(brandToken))
            .values.singleOrNull()
            ?: throw notFound(entityToken = brandToken, message = "Brand does not exist")
        return brandView
    }

    override fun invalidateBrands(tokens: Iterable<Token<BRAND>>) {
        brandsCache.invalidateAll(tokens)
    }

    private fun loadBrandViews(tokens: Set<Token<BRAND>>): Map<Token<BRAND>, BrandsCache.BrandView> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogBrandTable) { brand ->
                addIn(brand.token, tokens)
            }.list()
                .associate { queryResult ->
                    queryResult.token to BrandsCache.BrandView(
                        token = queryResult.token,
                        untranslatedName = queryResult.name,
                        active = queryResult.active,
                        shopCurrency = queryResult.shopCurrency,
                        ownerUserToken = queryResult.ownerUserToken,
                    )
                }
        }
    }
}
