package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.CarrierInfo
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount

interface ShipWithFaireService {

    fun availableCarriers(
        fromAddressToken: Token<ADDRESS>?,
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3,
        isInternal: Boolean,
        brandToken: Token<TokenType.BRAND>,
        parcels: List<Parcel>? = null,
        hasRegularUpsRates: Boolean = false,
    ): List<CarrierInfo>

    fun getApplicableCarrierAccounts(
        apiVendor: ShippingApiVendor,
        fromAddressToken: Token<ADDRESS>?,
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3,
        parcels: List<Parcel>? = null,
        isInternal: Boolean = false,
    ): List<ShipWithFaireCarrierAccount>

    /**
     * Get carrier accounts using only the context of the country where it's being shipped from.
     */
    fun getCarrierAccountsForFromCountry(
        fromAddressToken: Token<ADDRESS>?,
        fromCountry: ISO3166Alpha3,
    ): List<ShipWithFaireCarrierAccount>
}
