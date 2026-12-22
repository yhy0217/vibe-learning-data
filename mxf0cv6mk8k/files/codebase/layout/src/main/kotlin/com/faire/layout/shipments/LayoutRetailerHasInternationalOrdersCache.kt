package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.address.getMemberCountries
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.CountryGroup
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val MANY_INTERNATIONAL_ORDERS_THRESHOLD = 1L

/**
 * Layout's version of the monolith's RetailerHasInternationalOrdersCache.
 *
 * A retailer inside the EU is treated as domestic across the whole union, so intra-EU shipments do not count as
 * international. Retailers elsewhere count any shipment whose ship-from country differs from the shipping address.
 *
 * The count reads from the replicated `brand_orders` view, which only carries ship-to / ship-from country for rows
 * replicated after those columns were added. Until the republish backfill completes the count reads low, which
 * under-reports international history rather than failing.
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class LayoutRetailerHasInternationalOrdersCache @Inject constructor(
    private val transactor: Transactor,
    env: Env,
    caffeineProvider: CaffeineProvider,
) {
    private val retailerHasInternationalOrders = caffeineProvider.getWithRedisCaching(
        expireAfter = if (env.isStagingOrPrerelease) Duration.ofMinutes(30) else Duration.ofDays(2),
        cacheName = "LayoutRetailerHasInternationalOrdersCache.retailerHasInternationalOrders",
        valueTypeLiteral = object : TypeLiteral<Boolean>() {},
        batchLoadFunction = CaffeineProvider.toBatchFunction(::loadRetailerHasInternationalOrders),
        maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SHIPPING,
    )

    fun retailerHasManyInternationalOrders(retailerToken: Token<RETAILER>, retailerCountry: Country): Boolean? =
        retailerHasInternationalOrders.get(Key(retailerToken, retailerCountry))

    private fun loadRetailerHasInternationalOrders(key: Key): Boolean {
        return transactor.callReplicaReadOnly { session ->
            val euCountries = CountryGroup.EUROPEAN_UNION.getMemberCountries()
            val internationalOrderCount = BrandOrderQueries.countInternationalBrandOrdersForRetailer(
                session = session,
                retailerToken = key.retailerToken,
                retailerDomesticCountries = if (key.retailerCountry in euCountries) euCountries else setOf(),
            )
            internationalOrderCount > MANY_INTERNATIONAL_ORDERS_THRESHOLD
        }
    }

    private data class Key(val retailerToken: Token<RETAILER>, val retailerCountry: Country)
}
