// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.geo.PriceGeoConstraint

/**
 * Session-based and explicit price utilities for geo-specific prices.
 * Use this service to retrieve the geo-specific price for a given region or a user session.
 */
interface BackendProductOptionPriceProvider {
    fun get(
        session: ReadSession,
        dbOption: DbBackendProductOption,
        retailerCountry: Country? = null,
        priceGeoConstraint: PriceGeoConstraint? = null,
    ): Price?

    fun getUsdOrPlaceholder(
        session: ReadSession,
        dbOption: DbBackendProductOption,
    ): Price

    fun get(
        option: ProductOption,
        retailerCountry: Country? = null,
        priceGeoConstraint: PriceGeoConstraint? = null,
    ): Price?

    @Deprecated("Use get and handle the case where the price isn't in USD")
    fun getUsd(session: ReadSession, option: DbBackendProductOption): Price?
}
