package com.faire.shipments.service

import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShippingRate
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.shipping_rates.data.getFaireAdjustedCost

internal fun ShippingRateResultData.ShippingRateData.toProto(
    shipmentPricingPolicyType: ShipmentPricingPolicyType,
): ShippingRate {
    return ShippingRate(
        carrierName = this.carrierName,
        serviceName = this.serviceName,
        // Clients expect the cost field to contain the marked up and converted cost so that it can be directly
        // displayed to users.
        cost = this.getFaireAdjustedCost(shipmentPricingPolicyType),
        estimatedDuration = this.shippingDuration,
        apiVendor = this.apiVendor,
        apiVendorOrderId = this.apiVendorOrderId,
        listCost = this.listCost,
        retailCost = this.retailCost,
        faireCost = this.faireNonAdjustedCost, // The cost to Faire, which excludes any margin or markup
        faireUnInflatedCost = this.faireNonAdjustedUnInflatedCost,
        lineItems = this.lineItems,
        initialViewState = this.initialViewState,
        reasonRequired = this.reasonRequired,
    )
}
