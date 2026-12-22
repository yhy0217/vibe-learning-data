package com.faire.shipments.ship_with_faire

import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import com.faire.shipments.shipping_rates.data.getFaireAdjustedCost
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealShipWithFaireRateSorter @Inject constructor() : ShipWithFaireRateSorter {
    override fun sort(
        rates: List<ShippingRateData>,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData> {
        // Note that groupBy preserve sorting within the groups
        return rates
            .sortedBy { shippingRate ->
                shippingRate.getFaireAdjustedCost(shipmentPricingPolicyType)!!.amountCents
            }
            .groupBy { getCarrierOrderingKey(it.carrierName) }
            .values
            .flatten()
    }

    private fun getCarrierOrderingKey(carrierName: String): String {
        return when (ShipmentCarrier.fromEasyPostString(carrierName)) {
            ShipmentCarrier.UPS_DAP -> ShipmentCarrier.UPS.easyPostName
            else -> carrierName
        }.lowercase()
    }
}
