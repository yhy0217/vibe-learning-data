package com.faire.layout.homepage.logged_out

import com.faire.address.Country
import com.faire.address.isInCountryGroup
import com.faire.core.session.UserSessionLocation
import com.faire.proto.data.CountryGroup

internal enum class LoggedOutHomepageProductsCarouselType {
    GEO,
    GLOBAL,
}

/**
 * Chooses at most one logged-out homepage product carousel (geo vs global).
 * Uses [UserSessionLocation.country] only; null country is treated as USA (global).
 * Geo-eligible countries: EUROPE (includes GBR), CAN, AUS, and NZL.
 */
internal object LoggedOutHomepageProductsCarouselEligibilityResolver {
    fun resolveCarouselType(userLocation: UserSessionLocation): LoggedOutHomepageProductsCarouselType {
        val country = userLocation.country ?: Country.USA

        return when {
            country == Country.USA -> LoggedOutHomepageProductsCarouselType.GLOBAL
            isGeoEligibleCountry(country) -> LoggedOutHomepageProductsCarouselType.GEO
            else -> LoggedOutHomepageProductsCarouselType.GLOBAL
        }
    }

    private fun isGeoEligibleCountry(country: Country): Boolean {
        return country.isInCountryGroup(CountryGroup.EUROPE)
            || country == Country.CAN
            || country == Country.AUS
            || country == Country.NZL
    }
}
