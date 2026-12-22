package com.faire.shipping.estimates.actions

import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shipments.cost_prediction.ShippingCostEstimator
import com.faire.shipments.estimates.toGetShippingEstimatesRequestResponse
import com.faire.shipments.estimates.toShippingCostEstimatorRequest
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GetShippingEstimatesRequestResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetShippingEstimatesBlockingServer
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetShippingEstimatesRPCAction @Inject constructor(
    private val shippingCostEstimator: ShippingCostEstimator,
) : WebAction, ShippingRPCServiceApisGetShippingEstimatesBlockingServer {

    @BackendAccess
    // Loads the caller's session so it is forwarded to the inference feature store, which routes
    // session-less reads to a deprioritized ScyllaDB session.
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @LogResponse
    @Deadline(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS)
    @EndpointPriority(Priority.CRITICAL)
    @DoNotLogRequest
    override fun GetShippingEstimates(request: GetShippingEstimatesRequest): GetShippingEstimatesRequestResponse {
        val estimatorRequest = request.toShippingCostEstimatorRequest()
        val response = shippingCostEstimator.estimate(estimatorRequest)
        return response.toGetShippingEstimatesRequestResponse()
    }
}
