package com.faire.brand.promos

import com.faire.carts.persistence.BrandPromoCollectionRetailerTargetQueries
import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.carts.persistence.DbBrandOrderTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

@Singleton
internal class CartsBrandPromoCollectionFilteringServiceDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) : BrandPromoCollectionFilteringService.DataLoader {

    private val eligibleTargetedCollectionTokensCache =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "CartsBrandPromoCollectionFilteringServiceDataLoader.eligibleTargetedCollectionTokensV2",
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
        return transactor.callReplicaReadOnly { session ->
            val distinctBrandTokens = brandPromoCollections
                .mapNotNullToSet { it.brandToken?.toToken<BRAND>() }

            distinctBrandTokens.asSequence()
                .chunked(IN_CLAUSE_CHUNK_SIZE) { tokensChunk ->
                    session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrders ->
                        addEq(brandOrders.cid.retailerToken, retailerToken)
                        addIn(brandOrders.brandToken, tokensChunk)
                        addNotEq(brandOrders.state, BrandOrder.State.CANCELED)
                        project(brandOrders.brandToken)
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

    internal fun invalidateForRetailer(retailerToken: Token<RETAILER>) {
        eligibleTargetedCollectionTokensCache.delete(retailerToken)
    }
}
