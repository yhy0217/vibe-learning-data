package com.faire.shipments.insurance.api

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.easypost.EasyPostUserType
import com.faire.shipments.insurance.ShipmentInsuranceService
import com.faire.shipping.proto.BuyShipmentInsuranceRpcRequest
import com.faire.shipping.proto.BuyShipmentInsuranceRpcResponse
import com.faire.shipping.proto.GetShipmentInsuranceRateRpcRequest
import com.faire.shipping.proto.GetShipmentInsuranceRateRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
class ShipmentInsuranceApiService @Inject internal constructor(
    private val shipmentInsuranceService: ShipmentInsuranceService,
) {
    fun getInsuranceRate(
        request: GetShipmentInsuranceRateRpcRequest,
        brandToken: Token<BRAND>,
    ): GetShipmentInsuranceRateRpcResponse {
        val grossBrandTotal = request.grossBrandTotal
        requireRequest(grossBrandTotal != null) { "Missing grossBrandTotal" }

        val packageValueByVendorReference = request.packageValueByVendorReference

        requireRequest(packageValueByVendorReference.values.all { (it.amountCents ?: 0L) > 0L }) {
            "Package value must be greater than 0 for all packages"
        }
        // Summing per-package rates across currencies throws while reducing, and a lone foreign package would quote
        // silently in the wrong denomination, so reject the mismatch the way buy-insurance already does.
        requireRequest(packageValueByVendorReference.values.all { it.currency == grossBrandTotal.currency }) {
            "Package value currency must match the order's currency"
        }

        val shipmentInsuranceRate = shipmentInsuranceService.getShipmentInsuranceRate(
            grossBrandTotal = grossBrandTotal,
            packageValueByVendorReference = packageValueByVendorReference,
        )

        val showGlobalInsuranceOptInBanner = shipmentInsuranceService.shouldShowGlobalInsuranceOptInBanner(brandToken)

        return GetShipmentInsuranceRateRpcResponse(
            shipmentInsuranceRate = shipmentInsuranceRate,
            showGlobalInsuranceOptInBanner = showGlobalInsuranceOptInBanner,
        )
    }

    fun buyInsurance(
        request: BuyShipmentInsuranceRpcRequest,
    ): BuyShipmentInsuranceRpcResponse {
        requireRequest(request.shipmentInsuranceCost == null) {
            "Single parcel shipmentInsuranceCost is not allowed. " +
                "Please provide a set of vendor references and package values."
        }
        requireRequest(request.packageValueByVendorReference.isNotEmpty()) {
            "Please provide a set of vendor references and package values."
        }
        val shipmentInsuranceResults = shipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = request.shipmentTokens.map { it.toToken() },
            packageValueByVendorReference = request.packageValueByVendorReference,
            userType = request.userType ?: EasyPostUserType.PARENT_USER,
        )

        return BuyShipmentInsuranceRpcResponse(
            shipmentInsuranceResults = shipmentInsuranceResults,
        )
    }
}
