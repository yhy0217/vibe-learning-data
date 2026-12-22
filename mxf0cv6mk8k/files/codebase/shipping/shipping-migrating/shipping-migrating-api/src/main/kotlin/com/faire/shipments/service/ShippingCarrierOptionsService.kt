package com.faire.shipments.service

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.RetailerPalletPreference
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShippingCarrierOption

interface ShippingCarrierOptionsService {
    fun getShipmentTrackingCarrier(carrierSelectionName: String): ShipmentTrackingCarrier?

    fun getBrandShippingCarrierOptions(
        brandToken: Token<BRAND>?,
        shipFromCountry: Country?,
    ): List<ShippingCarrierOption>

    fun getAdditionalSoyoCarrierOptions(shipFromCountry: Country?): List<ShippingCarrierOption>

    fun getPalletShippingCarrierOptions(
        brandToken: Token<BRAND>,
        isBrandPalletShippingEligible: Boolean,
        loadRetailerPalletPreference: () -> RetailerPalletPreference?,
    ): List<ShippingCarrierOption>
}
