package com.faire.brand_page

import com.faire.brand.seams.BrandPageShowroomBrandChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandAudienceTable
import com.faire.layout.persistence.DbProductTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val IN_CLAUSE_CHUNK_SIZE = 2000

/**
 * A brand is a showroom brand when it is active, has a [com.faire.layout.persistence.DbBrandAudience] row with
 * `isElevatedMidPricePointPlus = true`, and has at least one product that is PUBLISHED and FOR_SALE.
 *
 * The product half reads the replicated products themselves, as the monolith's
 * `ProductQueries.findBrandsWithAtLeastOneProduct` does, so it only lags by replication.
 *
 * Answers are cached for 24 hours per brand token.
 */
@Singleton
internal class LayoutBrandPageShowroomBrandChecker @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : BrandPageShowroomBrandChecker {
    private val showroomBrandCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(24),
        cacheName = "LayoutBrandPageShowroomBrandChecker.showroomBrandCache",
        valueTypeLiteral = object : TypeLiteral<Boolean>() {},
        batchLoadFunction = ::loadShowroomBrandCache,
        maximumSize = 40_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.APPAREL_BRAND,
    )

    override fun isShowroomBrand(brandToken: Token<BRAND>): Boolean {
        return showroomBrandCache[brandToken] ?: false
    }

    internal fun loadShowroomBrandCache(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        return transactor.callReplicaReadOnly { session ->
            val audienceBrandTokens = findElevatedMidPricePointPlusActiveBrands(session, brandTokens)
            val brandsWithActiveProduct = findBrandsWithActiveProduct(session, audienceBrandTokens)
            brandTokens.associateWith { it in audienceBrandTokens && it in brandsWithActiveProduct }
        }
    }

    private fun findElevatedMidPricePointPlusActiveBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandAudienceTable) { row ->
            val brands = join(row.brand)
            addIn(row.token, brandTokens)
            addEq(brands.active, true)
            addEq(row.isElevatedMidPricePointPlus, true)
            project(row.token)
        }.set()
    }

    private fun findBrandsWithActiveProduct(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return brandTokens.chunked(IN_CLAUSE_CHUNK_SIZE).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbProductTable) { products ->
                addIn(products.brandToken, chunk)
                addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
                addEq(products.state, Product.State.FOR_SALE)
                project(products.brandToken)
            }.distinct().set()
        }
    }
}
