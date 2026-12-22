package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.GetBrandShippingOptionSummaryResponse
import com.faire.proto.shipping.api.GetShippingOptionsResponse.ShipWithFaireOption
import com.faire.shipments.addresses.data.ValidatedAddresses

interface ShippingOptionsService {
    fun getShipWithFaireOption(
        brandToken: Token<BRAND>,
        validatedAddresses: ValidatedAddresses,
        isInternalShipment: Boolean,
        parcels: List<Parcel>? = null,
        hasRegularUpsRates: Boolean = false,
    ): ShipWithFaireOption

    fun getShipWithFaireOption(
        shipWithFaireData: ShipWithFaireOptionData,
        parcels: List<Parcel>? = null,
        hasRegularUpsRates: Boolean = false,
    ): ShipWithFaireOption

    fun getBrandShippingOptionSummary(shipWithFaireData: ShipWithFaireOptionData): GetBrandShippingOptionSummaryResponse
}
