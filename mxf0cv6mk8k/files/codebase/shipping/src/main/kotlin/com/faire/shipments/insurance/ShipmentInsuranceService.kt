package com.faire.shipments.insurance

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.proto.data.FaireMoney
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.ShipmentInsurance
import com.faire.proto.shipping.api.ShipmentInsuranceRate

/**
 * Service interface that handles the insurance of shipments
 * (i.e. retrieving the insurance rate and buying the insurance)
 */
interface ShipmentInsuranceService {
    /**
     * The cost to insure a brand order, quoted from [packageValueByVendorReference] — the same per-package split that
     * [buyShipmentInsurance] will charge. Insurance is priced per shipment, so the quote is the sum of the per-package
     * rates and a multi-parcel order pays the minimum once per parcel.
     *
     * When [packageValueByVendorReference] is empty the order is quoted from [grossBrandTotal] as a single package,
     * which is correct for single-parcel orders and is what clients that predate the per-package quote send.
     */
    fun getShipmentInsuranceRate(
        grossBrandTotal: FaireMoney,
        packageValueByVendorReference: Map<String, FaireMoney> = mapOf(),
    ): ShipmentInsuranceRate

    fun buyShipmentInsurance(
        shipmentTokens: List<Token<SHIPMENT>>,
        packageValueByVendorReference: Map<String, FaireMoney>,
        userType: EasyPostUserType,
    ): List<ShipmentInsurance>

    fun shouldShowGlobalInsuranceOptInBanner(brandToken: Token<BRAND>): Boolean
}
