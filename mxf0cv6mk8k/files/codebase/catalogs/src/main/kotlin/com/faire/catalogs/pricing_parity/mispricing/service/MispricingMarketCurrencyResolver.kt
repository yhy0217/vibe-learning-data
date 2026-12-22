package com.faire.catalogs.pricing_parity.mispricing.service

import com.faire.address.toPriceGeoConstraint
import com.faire.api.requireRequestNotNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.GeoSpecificPricing
import com.faire.proto.geo.GeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Maps a market to the reference MSRP currency its mispricing issues are recorded in, so brand-facing
 * mispricing reads can be scoped to one market.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingMarketCurrencyResolver @Inject constructor(
    private val geoSpecificPricing: GeoSpecificPricing,
) {
    fun referenceMsrpCurrencyOf(geoConstraint: GeoConstraint): CurrencyUnit = requireRequestNotNull(
        geoSpecificPricing.getCurrencyForPriceGeoConstraint(geoConstraint.toPriceGeoConstraint()),
    ) { "country or countryGroup is not a pricing market." }
}
