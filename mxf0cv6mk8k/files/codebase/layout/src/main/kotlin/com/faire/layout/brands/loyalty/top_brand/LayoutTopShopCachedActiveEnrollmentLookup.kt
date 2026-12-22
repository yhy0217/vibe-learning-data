package com.faire.layout.brands.loyalty.top_brand

import com.faire.brand.loyalty.top_shop.TopShopCachedActiveEnrollmentLookup
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbBrandTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutTopShopCachedActiveEnrollmentLookup @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : TopShopCachedActiveEnrollmentLookup {
    private val topShopActiveEnrollmentCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(1),
        cacheName = "LayoutTopShopActiveEnrollmentCache",
        keyTypeLiteral = typeLiteral(),
        valueTypeLiteral = typeLiteral(),
        batchLoadFunction = ::loadTopShopActiveEnrollment,
        maximumSize = 100_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.BRAND_PAGE,
    )

    override fun filterCurrentEnrolledInProgram(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return filterCurrentEnrolledInProgramFromCache(brandTokens)
    }

    override fun filterCurrentEnrolledInProgramUncached(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return filterCurrentEnrolledInProgramUncachedFromDb(brandTokens)
    }

    private fun filterCurrentEnrolledInProgramFromCache(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return topShopActiveEnrollmentCache.getAll(brandTokens)
            .filterValues { it }
            .keys
    }

    private fun filterCurrentEnrolledInProgramUncachedFromDb(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()

        return transactor.callPrimaryReadOnly { session ->
            brandTokens
                .chunked(BrandQueries.maxNumbersOfTokensPerQuery())
                .flatMapTo(mutableSetOf()) { chunk ->
                    session.createYawnProjectedCriteria(DbBrandTable) { brands ->
                        addIn(brands.token, chunk)
                        addEq(brands.isCurrentlyTopShop, true)
                        project(brands.token)
                    }.set()
                }
        }
    }

    private fun loadTopShopActiveEnrollment(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        val activeEnrolledBrands = filterCurrentEnrolledInProgramUncached(brandTokens)

        return brandTokens.associateWith { brandToken -> (brandToken in activeEnrolledBrands) }
    }

    fun invalidateCache(brandTokens: Collection<Token<BRAND>>) {
        topShopActiveEnrollmentCache.invalidateAll(brandTokens)
    }
}
