package com.faire.carts.faireFundedGuaranteedShipping

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.FreeShippingInformation
import com.faire.shipments.cost_prediction.ShippingCostEstimateRequest
import com.faire.shipments.cost_prediction.ShippingCostEstimateResponse
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingPostProcessor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsNoopFaireFundedGuaranteedShippingPostProcessor @Inject constructor() :
    FaireFundedGuaranteedShippingPostProcessor {
    override fun maybeApply(
        request: ShippingCostEstimateRequest,
        response: ShippingCostEstimateResponse,
        freeShippingReasonsByBrand: Map<Token<BRAND>, FreeShippingInformation.FreeShippingReason?>,
        skipFaireFundedGuaranteedShipping: Boolean,
    ): ShippingCostEstimateResponse = response
}
