package com.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandFollowTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.search.brands.FollowedBrandsFetcher
import com.faire.yawn.project.YawnProjection
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.RETAILER_BRANDS_MANAGEMENT)
internal class LayoutFollowedBrandsFetcher @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : FollowedBrandsFetcher {
    private val followedBrandsCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(4L),
        cacheName = "followedBrands",
        valueTypeLiteral = object : TypeLiteral<List<BrandTokenAndUpdatedAt>>() {},
        batchLoadFunction = ::getFollowingBrandsForRetailers,
        maximumSize = 100_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.RETAILER_BRANDS_MANAGEMENT,
    )

    override fun getBrandTokens(retailerToken: Token<RETAILER>): Set<Token<BRAND>> {
        return followedBrandsCache.get(retailerToken)
            .mapToSet { it.brandToken }
    }

    override fun getBrandTokensByDescendingUpdatedAt(retailerToken: Token<RETAILER>): List<Token<BRAND>> {
        return followedBrandsCache.get(retailerToken)
            .asSequence()
            .distinctBy { it.brandToken }
            .sortedByDescending { it.updatedAt }
            .map { it.brandToken }
            .toList()
    }

    fun invalidateCacheForRetailers(retailerTokens: List<Token<RETAILER>>) {
        followedBrandsCache.invalidateAll(retailerTokens)
    }

    private fun getFollowingBrandsForRetailers(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, List<BrandTokenAndUpdatedAt>> {
        val followingBrandsForRetailers = transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbRetailerBrandFollowTable) { retailerBrandFollow ->
                addIn(retailerBrandFollow.cid.retailerToken, retailerTokens)
                addEq(retailerBrandFollow.deleted, false)

                project(
                    LayoutFollowedBrandsFetcher_RetailerFollowingBrandInfoProjection.create(
                        retailerBrandFollow.cid.retailerToken,
                        retailerBrandFollow.cid.brandToken,
                        retailerBrandFollow.sourceUpdatedAt,
                    ),
                )
            }
                .list()
                .groupBy({ it.retailerToken }, { BrandTokenAndUpdatedAt(it.brandToken, it.updatedAt) })
        }
        return retailerTokens.associateWith { followingBrandsForRetailers[it] ?: listOf() }
    }

    data class BrandTokenAndUpdatedAt(
        val brandToken: Token<BRAND>,
        val updatedAt: DateTime,
    )

    @YawnProjection
    data class RetailerFollowingBrandInfo(
        val retailerToken: Token<RETAILER>,
        val brandToken: Token<BRAND>,
        val updatedAt: DateTime,
    )
}
