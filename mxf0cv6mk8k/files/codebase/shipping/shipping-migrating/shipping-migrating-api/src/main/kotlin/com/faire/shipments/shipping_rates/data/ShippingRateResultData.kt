package com.faire.shipments.shipping_rates.data

import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShipmentPricingPolicyType.MARGIN_PRICING_POLICY
import com.faire.proto.data.ShipmentPricingPolicyType.SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShipmentPricingPolicyType.VOLUME_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.data.ShippingRate.LineItem
import com.faire.proto.data.ShippingRate.ShippingDuration
import com.faire.proto.data.ShippingRate.ViewState
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.Parcel

data class ShippingRateResultData(
    val shippingRatesData: List<Pair<Parcel, List<ShippingRateData>>>,
    val carrierMessages: List<CarrierMessage>,
    val upsDapErrorMessage: String? = null,
) {
    data class ShippingRateData(
        /**
         * The negotiated cost that Faire has with the carrier. EXCLUDES any margin and/or markup.
         */
        val faireNonAdjustedCost: FaireMoney,
        /**
         * The negotiated cost that Faire has with the carrier. INCLUDES User Funded Shipping Pricing Policy margin.
         */
        val faireAdjustedCostWithUserFundedShippingPricingPolicy: FaireMoney? = null,
        /**
         * The non-negotiated cost that Faire has with the carrier. Not used for anything, in practice.
         */
        val listCost: FaireMoney? = null,
        /**
         * The "in-store" rate that a retailer would pay without Faire's carrier account.
         */
        val retailCost: FaireMoney? = null,
        /**
         * The cost of the shipment to Faire before any inflation is made. This was initially introduced for UPS US
         * originated orders.
         * Notion: https://www.notion.so/faire/FedEx-and-UPS-competitive-strategy-e3b761b44e2a493c935b2dd41a50a50a
         */
        val faireNonAdjustedUnInflatedCost: FaireMoney,
        val apiVendor: ShippingApiVendor,
        val apiVendorOrderId: String? = null,
        val apiVendorParcelId: String? = null,
        val apiVendorRateId: String? = null,
        val serviceName: String,
        val carrierName: String,
        val carrierAccountId: String,
        val shippingDuration: ShippingDuration? = null,
        val deliveryDays: Int? = null,
        val lineItems: List<LineItem> = listOf(),
        val initialViewState: ViewState? = null,
        val reasonRequired: Boolean = false,
    )
}

fun ShippingRateResultData.ShippingRateData.getFaireAdjustedCost(
    shipmentPricingPolicyType: ShipmentPricingPolicyType,
): FaireMoney? {
    return when (shipmentPricingPolicyType) {
        USER_FUNDED_SHIPPING_PRICING_POLICY -> this.faireAdjustedCostWithUserFundedShippingPricingPolicy
        MARGIN_PRICING_POLICY, VOLUME_PRICING_POLICY, SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN -> null
    }
}
