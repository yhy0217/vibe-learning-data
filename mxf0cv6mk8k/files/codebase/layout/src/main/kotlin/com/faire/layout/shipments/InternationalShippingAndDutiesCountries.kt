package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.proto.data.Retailer

/**
 * Which retailers can be shown international shipping and duties messaging, such as the international welcome free
 * shipping. Retailers in the US or Canada, or without a known country, never are.
 */
internal object InternationalShippingAndDutiesCountries {
    private val DOMESTIC_COUNTRIES = setOf(Country.USA, Country.CAN)

    /** The [retailer]'s country, or null when the retailer is not shown international shipping and duties messaging. */
    fun messagingCountry(retailer: Retailer): Country? {
        return Country.from(retailer.country)?.takeUnless { it in DOMESTIC_COUNTRIES }
    }
}
