package com.faire.catalogs.products.validation.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.GeoSpecificPricing
import com.faire.proto.geo.PriceGeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.BRAND_PRICING)
@Singleton
internal class ProductPriceGeoConstraintValidator @Inject constructor(
    private val geoSpecificPricing: GeoSpecificPricing,
) {
    fun validateSupportedGeoConstraint(priceGeoConstraint: PriceGeoConstraint) {
        val countryCode = priceGeoConstraint.country
        val countryGroup = priceGeoConstraint.countryGroup

        // only one of country or countryGroup can be set, but if both are we will use the country and ignore the other

        val supportedGeoConstraints = geoSpecificPricing.getSupportedPriceGeoConstraints()
        // Validate country first before validating country group since country is more granular
        when {
            countryCode != null -> {
                if (PriceGeoConstraint(country = countryCode) !in supportedGeoConstraints) {
                    throw badRequest("cannot set geo-specific prices for country $countryCode")
                }
            }
            countryGroup != null -> {
                if (PriceGeoConstraint(countryGroup = countryGroup) !in supportedGeoConstraints) {
                    throw badRequest("cannot set geo-specific prices for countryGroup $countryGroup")
                }
            }
            else -> throw badRequest("invalid PriceGeoConstraint $priceGeoConstraint")
        }
    }

    fun validateSupportedCurrency(currency: CurrencyUnit, priceGeoConstraint: PriceGeoConstraint) {
        if (currency != geoSpecificPricing.getCurrencyForPriceGeoConstraint(priceGeoConstraint)) {
            if (priceGeoConstraint.country != null) {
                throw badRequest("currency $currency is not supported for country ${priceGeoConstraint.country}")
            } else {
                throw badRequest(
                    "currency $currency is not supported for countryGroup ${priceGeoConstraint.countryGroup}",
                )
            }
        }
    }
}
