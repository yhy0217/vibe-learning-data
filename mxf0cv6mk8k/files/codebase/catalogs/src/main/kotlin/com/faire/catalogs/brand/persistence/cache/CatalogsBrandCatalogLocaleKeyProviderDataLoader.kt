package com.faire.catalogs.brand.persistence.cache

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.persistence.queries.BrandCatalogLocaleQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.github.benmanes.caffeine.cache.LoadingCache
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.BRAND_CORE)
internal class CatalogsBrandCatalogLocaleKeyProviderDataLoader @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : BrandCatalogLocaleKeyProvider.DataLoader {
    /*
     * Collapses repeated brand-locale resolution into one shared cache lookup on hot localization paths.
     * Missing catalog locales are cached because absence is a valid resolved state, not a failed lookup. Redis-backed
     * Caffeine keeps pods from presenting different locale state after BrandEvent invalidation, and the TTL only bounds
     * missed invalidations.
     */
    private val defaultCatalogBuildLocaleKeyCache: LoadingCache<Token<BRAND>, CachedDefaultCatalogBuildLocaleKey> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = DEFAULT_CATALOG_BUILD_LOCALE_KEY_CACHE_TTL,
            cacheName = "CatalogsBrandCatalogLocaleKeyProvider.defaultCatalogBuildLocaleKey",
            valueTypeLiteral = typeLiteral<CachedDefaultCatalogBuildLocaleKey>(),
            batchLoadFunction = ::loadDefaultCatalogBuildLocaleKeys,
            maximumSize = DEFAULT_CATALOG_BUILD_LOCALE_KEY_CACHE_MAX_SIZE,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.BRAND_CORE,
        )

    override fun getDefaultCatalogBuildLocaleKey(brandToken: Token<BRAND>): LocaleKey? {
        return defaultCatalogBuildLocaleKeyCache.get(brandToken).localeKey
    }

    fun invalidateDefaultCatalogBuildLocaleKeys(brandTokens: Iterable<Token<BRAND>>) {
        defaultCatalogBuildLocaleKeyCache.invalidateAll(brandTokens)
    }

    override fun getActiveBrandCatalogLocales(brandToken: Token<BRAND>): Set<LocaleKey> {
        return transactor.callPrimaryReadOnly { session ->
            BrandCatalogLocaleQueries.getActiveBrandCatalogLocales(session, brandToken)
        }
    }

    private fun loadDefaultCatalogBuildLocaleKeys(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, CachedDefaultCatalogBuildLocaleKey> {
        val localeKeysByBrandToken = transactor.callPrimaryReadOnly { session ->
            BrandQueries.findCatalogBuildLocaleKeysByBrandTokens(session, brandTokens)
        }

        return brandTokens.associateWith { brandToken ->
            CachedDefaultCatalogBuildLocaleKey(localeKey = localeKeysByBrandToken[brandToken])
        }
    }
}

private data class CachedDefaultCatalogBuildLocaleKey(
    val localeKey: LocaleKey?,
)

private val DEFAULT_CATALOG_BUILD_LOCALE_KEY_CACHE_TTL: Duration = Duration.ofMinutes(10)
private const val DEFAULT_CATALOG_BUILD_LOCALE_KEY_CACHE_MAX_SIZE = 50_000L
