package com.faire.shipments.shipping_rates.data

import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostForm
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.shipping.Parcel
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData

data class ShippableParcel(
    val parcel: Parcel,
    val selectedRate: ShippingRateData,
    val trackingCode: String,
    val shippingLabelUrl: String,
    val commercialInvoiceUrl: String?,
    val signatureCost: FaireMoney?,
    val reference: String?,
    // This field will be populated if converted from an EasyPostShipment
    private val easyPostShipment: EasyPostShipment?,
) {
    val easyPostForms: List<EasyPostForm>
        get() = easyPostShipment?.forms ?: listOf()
    val easyPostCustomsInfo: EasyPostCustomsInfo?
        get() = easyPostShipment?.customs_info
    val easyPostTracker: EasyPostTracker?
        get() = easyPostShipment?.tracker
    val easyPostDeliveryConfirmation: EasyPostShipment.Options.DeliveryConfirmation?
        get() = easyPostShipment?.options?.delivery_confirmation
    val easyPostIncoterm: EasyPostShipment.Options.Incoterms?
        get() = easyPostShipment?.options?.incoterm
    /**
     * The negotiated cost that Faire has with the carrier. EXCLUDES any margin and/or markup.
     */
    val faireNonAdjustedCost: FaireMoney
        get() = selectedRate.faireNonAdjustedCost
    /**
     * The negotiated cost that Faire has with the carrier. INCLUDES User Funded Shipping Pricing Policy margin.
     */
    val faireAdjustedCostWithUserFundedShippingPricingPolicy: FaireMoney?
        get() = selectedRate.faireAdjustedCostWithUserFundedShippingPricingPolicy
    /**
     * The non-negotiated cost that Faire has with the carrier. Not used for anything, in practice.
     */
    val listCost: FaireMoney?
        get() = selectedRate.listCost
    /**
     * The "in-store" rate that a retailer would pay without Faire's carrier account.
     */
    val retailCost: FaireMoney?
        get() = selectedRate.retailCost
    /**
     * The cost of the shipment to Faire before any inflation is made. This was initially introduced for UPS US
     * originated orders.
     * Notion: https://www.notion.so/faire/FedEx-and-UPS-competitive-strategy-e3b761b44e2a493c935b2dd41a50a50a
     */
    val faireNonAdjustedUnInflatedCost: FaireMoney
        get() = selectedRate.faireNonAdjustedUnInflatedCost

    val apiVendor: ShippingApiVendor
        get() = selectedRate.apiVendor
    val apiVendorParcelId: String
        get() = selectedRate.apiVendorParcelId!!
}

fun ShippableParcel.getFaireAdjustedCost(shipmentPricingPolicyType: ShipmentPricingPolicyType): FaireMoney? {
    return when (shipmentPricingPolicyType) {
        ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY,
        -> this.faireAdjustedCostWithUserFundedShippingPricingPolicy
        ShipmentPricingPolicyType.MARGIN_PRICING_POLICY,
        ShipmentPricingPolicyType.VOLUME_PRICING_POLICY,
        ShipmentPricingPolicyType.SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN,
        -> null
    }
}
