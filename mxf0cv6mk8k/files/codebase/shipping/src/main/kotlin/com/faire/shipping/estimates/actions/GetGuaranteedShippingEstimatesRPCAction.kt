package com.faire.shipping.estimates.actions

import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.proto.GetGuaranteedShippingEstimatesRequest
import com.faire.shipping.proto.GetGuaranteedShippingEstimatesResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetGuaranteedShippingEstimatesBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetGuaranteedShippingEstimatesRPCAction @Inject constructor() :
    WebAction, ShippingRPCServiceApisGetGuaranteedShippingEstimatesBlockingServer {

    @BackendAccess
    @LogResponse
    @DoNotLogRequest
    override fun GetGuaranteedShippingEstimates(request: GetGuaranteedShippingEstimatesRequest): GetGuaranteedShippingEstimatesResponse {
        // TODO (Luke Ning): Implement guaranteed shipping estimates logic
        return GetGuaranteedShippingEstimatesResponse()
    }
}
