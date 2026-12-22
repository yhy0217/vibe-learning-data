package com.faire.shipping.client.fulfillment

import com.faire.core.http.safeExecute
import com.faire.shipping.proto.CreateBatchedFulfillmentRequestRpcRequest
import com.faire.shipping.proto.CreateBatchedFulfillmentRequestRpcResponse
import com.faire.shipping.proto.CreateFulfillmentRequestRpcRequest
import com.faire.shipping.proto.CreateFulfillmentRequestRpcResponse
import com.faire.shipping.proto.FilterBrandsWithFulfillmentConfigEnabledRpcRequest
import com.faire.shipping.proto.FilterBrandsWithFulfillmentConfigEnabledRpcResponse
import com.faire.shipping.proto.FulfillmentRPCServiceApisClient
import com.faire.shipping.proto.GetInboundShipmentSummaryRpcRequest
import com.faire.shipping.proto.GetInboundShipmentSummaryRpcResponse
import com.faire.shipping.proto.HasSubmittedInboundShipmentRpcRequest
import com.faire.shipping.proto.HasSubmittedInboundShipmentRpcResponse
import com.faire.shipping.proto.PauseInventorySyncRpcRequest
import com.faire.shipping.proto.PauseInventorySyncRpcResponse
import com.faire.shipping.proto.ResumeInventorySyncRpcRequest
import com.faire.shipping.proto.ResumeInventorySyncRpcResponse
import com.faire.shipping.proto.ValidateFulfillmentRequestReadyRpcRequest
import com.faire.shipping.proto.ValidateFulfillmentRequestReadyRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RPCShippingServiceFulfillmentClientAdapter @Inject internal constructor(
    private val fulfillmentRPCServiceApisClient: FulfillmentRPCServiceApisClient,
) : ShippingServiceFulfillmentClient {

    override fun createFulfillmentRequest(
        request: CreateFulfillmentRequestRpcRequest,
    ): CreateFulfillmentRequestRpcResponse {
        return fulfillmentRPCServiceApisClient.CreateFulfillmentRequest().safeExecute(request) { _, e -> throw e }
    }

    override fun createBatchedFulfillmentRequest(
        request: CreateBatchedFulfillmentRequestRpcRequest,
    ): CreateBatchedFulfillmentRequestRpcResponse {
        return fulfillmentRPCServiceApisClient.CreateBatchedFulfillmentRequest().safeExecute(request) { _, e -> throw e }
    }

    override fun filterBrandsWithFulfillmentConfigEnabled(
        request: FilterBrandsWithFulfillmentConfigEnabledRpcRequest,
    ): FilterBrandsWithFulfillmentConfigEnabledRpcResponse {
        return fulfillmentRPCServiceApisClient.FilterBrandsWithFulfillmentConfigEnabled().safeExecute(request) { _, e -> throw e }
    }

    override fun validateFulfillmentRequestReady(
        request: ValidateFulfillmentRequestReadyRpcRequest,
    ): ValidateFulfillmentRequestReadyRpcResponse {
        return fulfillmentRPCServiceApisClient.ValidateFulfillmentRequestReady().safeExecute(request) { _, e -> throw e }
    }

    override fun hasSubmittedInboundShipment(
        request: HasSubmittedInboundShipmentRpcRequest,
    ): HasSubmittedInboundShipmentRpcResponse {
        return fulfillmentRPCServiceApisClient.HasSubmittedInboundShipment().safeExecute(request) { _, e -> throw e }
    }

    override fun getInboundShipmentSummary(
        request: GetInboundShipmentSummaryRpcRequest,
    ): GetInboundShipmentSummaryRpcResponse {
        return fulfillmentRPCServiceApisClient.GetInboundShipmentSummary()
            .safeExecute(request) { _, e -> throw e }
    }

    override fun pauseInventorySync(request: PauseInventorySyncRpcRequest): PauseInventorySyncRpcResponse {
        return fulfillmentRPCServiceApisClient.PauseInventorySync().safeExecute(request) { _, e -> throw e }
    }

    override fun resumeInventorySync(request: ResumeInventorySyncRpcRequest): ResumeInventorySyncRpcResponse {
        return fulfillmentRPCServiceApisClient.ResumeInventorySync().safeExecute(request) { _, e -> throw e }
    }
}
