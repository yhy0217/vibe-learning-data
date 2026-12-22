package com.faire.layout.homepage.logged_out

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.address.abbreviation
import com.faire.core.session.UserSessionLocation
import com.faire.proto.data.StateOrProvince

/**
 * Utilities for creating geo-specific path identifiers for TopSellingHomepageProductImageDynamoProvider.
 */
internal object GeoPathIdentifierResolver {
    fun getUserGeoPathIdentifiers(
        categoryPathIdentifier: String,
        userLocation: UserSessionLocation,
    ): List<String> {
        val country = userLocation.country ?: Country.USA
        val continentCode = Continent.getContinentFromCountry(country)?.continentCode ?: return listOf()

        val countryCode = country.iso3166alpha3
        val stateOrProvince = if (userLocation.country == null) {
            userLocation.stateOrProvince ?: StateOrProvince.USA_CA
        } else {
            userLocation.stateOrProvince
        }
        val stateCode = stateOrProvince?.abbreviation

        return listOfNotNull(
            if (stateCode != null) {
                "$continentCode|$countryCode|$stateCode+$categoryPathIdentifier"
            } else {
                null
            },
            "$continentCode|$countryCode+$categoryPathIdentifier",
            "$continentCode+$categoryPathIdentifier",
            "GLOBAL+$categoryPathIdentifier",
        )
    }
}
