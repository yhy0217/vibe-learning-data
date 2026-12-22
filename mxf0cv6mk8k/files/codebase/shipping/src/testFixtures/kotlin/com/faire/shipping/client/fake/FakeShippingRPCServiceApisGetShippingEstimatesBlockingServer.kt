package com.faire.shipping.client.fake

import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.shipments.cost_prediction.ShippingCostEstimator
import com.faire.shipments.estimates.toGetShippingEstimatesRequestResponse
import com.faire.shipments.estimates.toShippingCostEstimatorRequest
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GetShippingEstimatesRequestResponse
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisGetShippingEstimatesBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Self-contained fake for the `GetShippingEstimates` RPC. Mirrors `GetShippingEstimatesRPCAction`:
 * the estimate is a stateless computation, so the fake runs the same core [ShippingCostEstimator]
 * the service would, using only the wire contract and core conversions. It deliberately takes no
 * dependency on the service's `*-migrating` code.
 */
@Singleton
class FakeShippingRPCServiceApisGetShippingEstimatesBlockingServer @Inject internal constructor(
    private val shippingCostEstimator: ShippingCostEstimator,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : ShippingRPCServiceApisGetShippingEstimatesBlockingServer {
    override fun GetShippingEstimates(
        request: GetShippingEstimatesRequest,
    ): GetShippingEstimatesRequestResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::GetShippingEstimates,
            request,
        )

        return shippingCostEstimator.estimate(request.toShippingCostEstimatorRequest())
            .toGetShippingEstimatesRequestResponse()
    }
}
