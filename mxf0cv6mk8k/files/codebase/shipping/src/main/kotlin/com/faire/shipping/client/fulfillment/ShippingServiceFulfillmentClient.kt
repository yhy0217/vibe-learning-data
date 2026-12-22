package com.faire.shipping.client.fulfillment

import com.faire.shipping.proto.CreateBatchedFulfillmentRequestRpcRequest
import com.faire.shipping.proto.CreateBatchedFulfillmentRequestRpcResponse
import com.faire.shipping.proto.CreateFulfillmentRequestRpcRequest
import com.faire.shipping.proto.CreateFulfillmentRequestRpcResponse
import com.faire.shipping.proto.FilterBrandsWithFulfillmentConfigEnabledRpcRequest
import com.faire.shipping.proto.FilterBrandsWithFulfillmentConfigEnabledRpcResponse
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

/**
 * Client interface for calling the Shipping Service Fulfillment RPC service.
 * Used to create fulfillment requests in the shipping service.
 */
interface ShippingServiceFulfillmentClient {
    fun createFulfillmentRequest(request: CreateFulfillmentRequestRpcRequest): CreateFulfillmentRequestRpcResponse

    fun createBatchedFulfillmentRequest(
        request: CreateBatchedFulfillmentRequestRpcRequest,
    ): CreateBatchedFulfillmentRequestRpcResponse

    fun filterBrandsWithFulfillmentConfigEnabled(
        request: FilterBrandsWithFulfillmentConfigEnabledRpcRequest,
    ): FilterBrandsWithFulfillmentConfigEnabledRpcResponse

    fun validateFulfillmentRequestReady(
        request: ValidateFulfillmentRequestReadyRpcRequest,
    ): ValidateFulfillmentRequestReadyRpcResponse

    fun hasSubmittedInboundShipment(
        request: HasSubmittedInboundShipmentRpcRequest,
    ): HasSubmittedInboundShipmentRpcResponse

    fun getInboundShipmentSummary(
        request: GetInboundShipmentSummaryRpcRequest,
    ): GetInboundShipmentSummaryRpcResponse

    fun pauseInventorySync(request: PauseInventorySyncRpcRequest): PauseInventorySyncRpcResponse

    fun resumeInventorySync(request: ResumeInventorySyncRpcRequest): ResumeInventorySyncRpcResponse
}
