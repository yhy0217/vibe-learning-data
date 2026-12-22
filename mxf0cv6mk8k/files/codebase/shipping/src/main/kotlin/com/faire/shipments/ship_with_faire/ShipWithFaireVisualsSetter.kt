package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.shipping_rates.data.ShippingRateResultData

/**
 * This interface is used to set visual fields to be used by front-end when displaying rates
 * Some examples of visual settings:
 *  - whether or not to display badges like "recommended" or "eco friendly"
 *  - whether or not to display the shipping option by default or hide it beneath the "see more options" CTA
 */
internal interface ShipWithFaireVisualsSetter {
    fun setVisuals(
        rates: List<ShippingRateResultData.ShippingRateData>,
        brandToken: Token<BRAND>,
        validatedAddresses: ValidatedAddresses,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateResultData.ShippingRateData>
}
