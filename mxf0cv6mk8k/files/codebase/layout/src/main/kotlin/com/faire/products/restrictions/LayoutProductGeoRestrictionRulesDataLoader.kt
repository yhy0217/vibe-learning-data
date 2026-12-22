package com.faire.products.restrictions

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.ProductGeoRestrictionQueries
import com.faire.layout.retailers.bestAddressCountry
import com.faire.layout.retailers.bestAddressState
import com.faire.layout.retailers.country
import com.faire.layout.retailers.lastOrderedAt
import com.faire.persistence.Transactor
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductGeoRestrictionData
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductRestrictionsRetailer
import com.faire.proto.data.StateOrProvince
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val CACHE_TTL = Duration.ofHours(1)

@Singleton
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class LayoutProductGeoRestrictionRulesDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) : ProductGeoRestrictionRules.DataLoader {
    private val restrictionsCache: LoadingCacheClient<ProductGeoRestrictionCacheKey, List<ProductGeoRestrictionData>> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "LayoutProductGeoRestrictionRulesDataLoader.productGeoRestrictions",
            expireAfter = CACHE_TTL,
            valueTypeLiteral = object : TypeLiteral<List<ProductGeoRestrictionData>>() {},
            loader = ::loadProductGeoRestrictions,
            cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.PRODUCT_GEO_AVAILABILITY,
        )

    override fun getRetailer(retailerToken: Token<RETAILER>): ProductRestrictionsRetailer {
        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken)
        return ProductRestrictionsRetailer(
            token = retailerToken,
            bestAddressState = layoutRetailer?.bestAddressState(),
            bestAddressCountry = layoutRetailer?.bestAddressCountry(),
            country = layoutRetailer?.country(),
            onlineOnly = layoutRetailer?.isOnlineOnly == true,
            socialSeller = layoutRetailer?.isSocialSeller == true,
            lastOrderAt = layoutRetailer?.lastOrderedAt(),
        )
    }

    override fun getProductGeoRestrictions(
        productTokens: Set<Token<PRODUCT>>,
        country: Country,
        stateOrProvince: StateOrProvince?,
    ): List<ProductGeoRestrictionData> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        val cacheKeys = productTokens.mapToSet { ProductGeoRestrictionCacheKey(country, stateOrProvince, it) }
        return restrictionsCache.getAll(cacheKeys).values.flatten()
    }

    private fun loadProductGeoRestrictions(
        cacheKeys: Set<ProductGeoRestrictionCacheKey>,
    ): Map<ProductGeoRestrictionCacheKey, List<ProductGeoRestrictionData>> {
        val restrictionsByCacheKey = mutableMapOf<ProductGeoRestrictionCacheKey, List<ProductGeoRestrictionData>>()

        cacheKeys.groupBy { it.country to it.stateOrProvince }
            .forEach { (region, keys) ->
                val (country, stateOrProvince) = region
                val restrictionsByProduct = queryProductGeoRestrictions(keys.mapToSet { it.productToken }, country, stateOrProvince)
                    .groupBy { it.productToken }
                for (key in keys) {
                    restrictionsByCacheKey[key] = restrictionsByProduct[key.productToken].orEmpty()
                }
            }

        return cacheKeys.associateWith { restrictionsByCacheKey[it].orEmpty() }
    }

    private fun queryProductGeoRestrictions(
        productTokens: Set<Token<PRODUCT>>,
        country: Country,
        stateOrProvince: StateOrProvince?,
    ): List<ProductGeoRestrictionData> {
        val restrictions = transactor.callReplicaReadOnly { session ->
            ProductGeoRestrictionQueries.getActiveRestrictionsByProductTokens(
                session = session,
                productTokens = productTokens,
                retailerCountry = country,
                retailerState = stateOrProvince,
            )
        }

        return restrictions.map { restriction ->
            ProductGeoRestrictionData(
                productToken = restriction.productToken,
                country = restriction.country,
                stateOrProvince = restriction.stateOrProvince,
                restrictionScope = restriction.restrictionScope,
            )
        }
    }

    private data class ProductGeoRestrictionCacheKey(
        val country: Country,
        val stateOrProvince: StateOrProvince?,
        val productToken: Token<PRODUCT>,
    )
}
