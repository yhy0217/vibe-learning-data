// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.address.toPriceGeoConstraint
import com.faire.core.cache.WireAdapter
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.geo.PriceGeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.product.ProductOptionPriceProvider as BaseProductOptionPriceProvider

/**
 * Session-based and explicit price utilities for geo-specific prices.
 * Use this class to retrieve the geo-specific price for a given region or a user session.
 */
@Singleton
internal class RealBackendProductOptionPriceProvider @Inject internal constructor(
    private val wireAdapter: WireAdapter,
    private val priceProvider: BaseProductOptionPriceProvider,
) : BackendProductOptionPriceProvider {
    override fun get(
        session: ReadSession,
        dbOption: DbBackendProductOption,
        retailerCountry: Country?,
        priceGeoConstraint: PriceGeoConstraint?,
    ): Price? {
        return priceProvider.get(getHibernatePricesSet(session, dbOption), retailerCountry, priceGeoConstraint)
    }

    override fun getUsdOrPlaceholder(
        session: ReadSession,
        dbOption: DbBackendProductOption,
    ): Price {
        return priceProvider.getUsdOrPlaceholder(getHibernatePricesSet(session, dbOption))
    }

    override fun get(
        option: ProductOption,
        retailerCountry: Country?,
        priceGeoConstraint: PriceGeoConstraint?,
    ): Price? {
        return priceProvider.get(option, retailerCountry, priceGeoConstraint)
    }

    @Deprecated("Use get and handle the case where the price isn't in USD")
    override fun getUsd(session: ReadSession, option: DbBackendProductOption): Price? {
        val prices = getHibernatePricesSet(session, option)
        return priceProvider.getUsd(prices)
    }

    private fun getHibernatePricesSet(session: ReadSession, dbOption: DbBackendProductOption): PricesMap<Price> {
        return PricesMap(
            brandToken = dbOption.brandToken,
            prices = dbOption.prices.asSequence()
                .map { wireAdapter.toWire(it) }
                .filter { it.geoConstraint != null }
                .associateBy { it.geoConstraint!!.toPriceGeoConstraint() },
        )
    }
}
