package com.faire.layout.logged_out_store_type_page

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.proto.data.RetailerNuxGeo

internal object RetailerNuxGeoFromCountry {
    fun resolve(country: Country?): RetailerNuxGeo {
        if (country == null) return RetailerNuxGeo.RETAILER_NUX_GEO_UNKNOWN
        val continent = Continent.getContinentFromCountry(country)
            ?: return RetailerNuxGeo.RETAILER_NUX_GEO_UNKNOWN
        return when (continent) {
            Continent.NorthAmerica -> RetailerNuxGeo.NA
            Continent.Europe -> RetailerNuxGeo.EU
            Continent.Oceania -> RetailerNuxGeo.OC
            Continent.Africa,
            Continent.Antarctica,
            Continent.Asia,
            Continent.SouthAmerica,
            -> RetailerNuxGeo.RETAILER_NUX_GEO_UNKNOWN
        }
    }
}
