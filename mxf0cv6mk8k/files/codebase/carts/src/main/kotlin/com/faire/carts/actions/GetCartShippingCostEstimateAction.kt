package com.faire.carts.actions

import com.faire.carts.proto.CartsServiceGetCartShippingCostEstimateBlockingServer
import com.faire.carts.proto.GetCartShippingCostEstimateRequest
import com.faire.carts.proto.GetCartShippingCostEstimateResponse
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipments.ShippingCostEstimateFetcher
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class GetCartShippingCostEstimateAction @Inject constructor(
    private val shippingCostEstimateFetcher: ShippingCostEstimateFetcher,
) : WebAction, CartsServiceGetCartShippingCostEstimateBlockingServer {
    @AnyServiceAccess
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun GetCartShippingCostEstimate(
        request: GetCartShippingCostEstimateRequest,
    ): GetCartShippingCostEstimateResponse {
        requireNotNull(request.cartToken) { "A cartToken is required" }

        val estimateResults = shippingCostEstimateFetcher.getShippingCostEstimateResults(
            cartToken = request.cartToken!!.toToken(),
            brandTokens = request.brandTokens.map { it.toToken() },
        )

        return GetCartShippingCostEstimateResponse(shippingCostEstimateResults = estimateResults)
    }
}
