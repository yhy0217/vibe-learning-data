package com.faire.brand_page

import com.faire.address.Country
import com.faire.brand.seams.BrandPageMadeInCountriesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.Transactor
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * The countries a brand's catalog is made in:
 * - A brand whose `lastProductAddedAt` is null, or that is not replicated, yields an empty set.
 * - Otherwise the set is the distinct non-null `madeInCountry` of the brand's published, for-sale products
 *   ([ProductsQueries.getMadeInCountriesForBrand]).
 * - The result is cached for one hour, keyed on `(brandToken, lastProductAddedAt)`. A newer `lastProductAddedAt` is a
 *   new key. The brand and its products replicate through separate events, so a set computed before a new product's
 *   row lands can be cached under the new key; the short TTL bounds that staleness. (The monolith reads both from one
 *   database and caches for 15 days.)
 *
 * `DbProduct.madeInCountry` is stored as `Country.name` (`@Enumerated(EnumType.STRING)`), which is always the
 * ISO 3166 alpha-3 code (`CountryTest."All Countries are named with their iso3 name"`).
 */
@Singleton
internal class LayoutBrandPageMadeInCountriesFetcher @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : BrandPageMadeInCountriesFetcher {
    private val madeInCountriesCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(1),
        cacheName = "LayoutBrandPageMadeInCountriesFetcher.madeInCountriesCache",
        valueTypeLiteral = object : TypeLiteral<Set<Country>>() {},
        batchLoadFunction = ::batchLoadFunction,
        maximumSize = 150_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.BRAND_PAGE,
    )

    override fun getMadeInCountriesForBrand(brandToken: Token<BRAND>): Set<Country> {
        val lastProductAddedAt = transactor.callReplicaReadOnly { session ->
            BrandQueries.getBrandLastProductAddedAtByToken(session, brandToken)
        } ?: return setOf()

        return madeInCountriesCache.get(MadeInCountriesKey(brandToken, lastProductAddedAt.millis))
    }

    private fun batchLoadFunction(keys: Set<MadeInCountriesKey>): Map<MadeInCountriesKey, Set<Country>> {
        return transactor.callReplicaReadOnly { session ->
            keys.associateWith { ProductsQueries.getMadeInCountriesForBrand(session, it.brandToken) }
        }
    }

    private data class MadeInCountriesKey(
        val brandToken: Token<BRAND>,
        val lastProductAddedAt: Long,
    )
}
