package com.faire.shipments.insurance

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.proto.data.FaireMoney
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.ShipmentInsuranceInfo
import com.faire.proto.shipping.api.ShipmentInsuranceRate

/**
 * Interface that handles the insurance of shipments
 * (i.e. retrieving the insurance rate and buying the insurance)
 */
interface ShipmentInsuranceApiClient {
    /**
     * The cost to insure a *single* shipment declaring [insuredValue]. Both the percentage fee and the minimum apply
     * per shipment, matching how EasyPost prices each insurance purchase. An order spanning several parcels is
     * therefore the sum of one of these per parcel — never a single rate over the order total.
     */
    fun getShipmentInsuranceRate(
        insuredValue: FaireMoney,
    ): ShipmentInsuranceRate

    fun buyShipmentInsurance(
        shipmentToken: Token<SHIPMENT>,
        vendorShipmentId: String,
        insuranceAmount: FaireMoney,
        vendorReference: String?,
        userType: EasyPostUserType,
        brandToken: Token<BRAND>? = null,
    ): ShipmentInsuranceInfo

    /**
     * Attempts purchasing insurance for a shipment via easypost.
     * Returns null if insurance was not able to be purchased
     */
    fun buyShipmentInsuranceSafe(
        shipmentToken: Token<SHIPMENT>,
        vendorShipmentId: String,
        insuranceAmount: FaireMoney,
        vendorReference: String?,
        userType: EasyPostUserType,
        brandToken: Token<BRAND>? = null,
    ): ShipmentInsuranceInfo?
}
