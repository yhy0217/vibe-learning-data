package com.faire.shipments.ship_with_faire

import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData

internal interface ShipWithFaireRateSorter {
    fun sort(
        rates: List<ShippingRateData>,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData>
}
