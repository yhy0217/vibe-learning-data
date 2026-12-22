package com.faire.brand.promos

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.BrandPromoCollectionRetailerTargetQueries
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class LayoutBrandPromoCollectionFilteringServiceDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) :
    BrandPromoCollectionFilteringService.DataLoader {
    private val eligibleTargetedCollectionTokensCache =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "BrandPromoCollectionFilteringService.eligibleTargetedCollectionTokensV2",
            expireAfter = Duration.ofDays(1L),
            valueTypeLiteral = typeLiteral<Map<Token<BRAND_PROMO_COLLECTION>, DateTime?>>(),
            loader = { retailerTokens: Set<Token<RETAILER>> ->
                transactor.callPrimaryReadOnly { session ->
                    retailerTokens.associateWith { retailerToken ->
                        BrandPromoCollectionRetailerTargetQueries.findCollectionTokensWithExpiriesForRetailer(
                            session = session,
                            retailerToken = retailerToken,
                        )
                    }
                }
            },
            cacheSerializationPerformance = CacheSerializationPerformance.V2,
            productArea = ProductArea.BRAND_PROMOS,
        )

    override fun getBrandsWithUncanceledOrders(
        brandPromoCollections: List<BrandPromoCollection>,
        retailerToken: Token<RETAILER>,
    ): Set<Token<BRAND>> {
        val distinctBrandTokens = brandPromoCollections
            .mapNotNullToSet { it.brandToken?.toToken<BRAND>() }
        if (distinctBrandTokens.isEmpty()) return setOf()

        return transactor.callReplicaReadOnly { session ->
            distinctBrandTokens.asSequence()
                .chunked(IN_CLAUSE_CHUNK_SIZE) { tokensChunk ->
                    session.createYawnProjectedCriteria(DbBrandOrderTable) { row ->
                        addEq(row.retailerToken, retailerToken)
                        addIn(row.brandToken, tokensChunk)
                        addNotEq(row.state, BrandOrder.State.CANCELED)
                        project(row.brandToken)
                    }.distinct().set()
                }
                .flatten()
                .toSet()
        }
    }

    override fun getEligibleTargetedCollectionTokens(
        retailerToken: Token<RETAILER>,
    ): Set<Token<BRAND_PROMO_COLLECTION>> {
        val now = clock.currentDateTime()
        return eligibleTargetedCollectionTokensCache.get(retailerToken)
            .filterValues { expiresAt -> expiresAt == null || expiresAt.isAfter(now) }
            .keys
    }

    override fun getTargetedCollectionTokensWithFutureExpiry(
        retailerToken: Token<RETAILER>,
    ): Set<Token<BRAND_PROMO_COLLECTION>> {
        val now = clock.currentDateTime()
        return eligibleTargetedCollectionTokensCache.get(retailerToken)
            .filterValues { expiresAt -> expiresAt != null && expiresAt.isAfter(now) }
            .keys
    }

    fun getExpiryForCollection(
        retailerToken: Token<RETAILER>,
        collectionToken: Token<BRAND_PROMO_COLLECTION>,
    ): DateTime? {
        return eligibleTargetedCollectionTokensCache.get(retailerToken)[collectionToken]
    }

    fun invalidateForRetailer(retailerToken: Token<RETAILER>) {
        eligibleTargetedCollectionTokensCache.delete(retailerToken)
    }
}
