package com.faire.shipping.client.fulfillment

import com.faire.common.test.ResettableFake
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
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeShippingServiceFulfillmentClient @Inject constructor() : ShippingServiceFulfillmentClient, ResettableFake {
    private val requests = mutableListOf<CreateFulfillmentRequestRpcRequest>()
    private val capturedBatchedRequests = mutableListOf<CreateBatchedFulfillmentRequestRpcRequest>()
    private val capturedFilterBrandsRequests = mutableListOf<FilterBrandsWithFulfillmentConfigEnabledRpcRequest>()

    var shouldThrowException: Boolean = false
    var exceptionToThrow: Exception = RuntimeException("Test exception")

    /**
     * Controls the default behavior for [filterBrandsWithFulfillmentConfigEnabled].
     * When `true` (default), all requested brand tokens are returned as enabled.
     * When `false`, an empty list is returned (all brands disabled).
     */
    var configEnabledByDefault: Boolean = true

    var disabledBrandTokens: Set<String> = setOf()

    var filterBrandsException: RuntimeException? = null

    var unmappedProductOptionTokens: Set<String> = setOf()

    var validateFulfillmentRequestReadyFailure: RuntimeException? = null

    var brandTokensWithSubmittedInboundShipment: Set<String> = setOf()

    var inboundShipmentSummaryByBrandToken: Map<String, GetInboundShipmentSummaryRpcResponse> = mapOf()

    var inboundShipmentSummaryFailure: RuntimeException? = null

    var onBatchedRequest: () -> Unit = {}

    private val capturedPauseInventorySyncRequests = mutableListOf<PauseInventorySyncRpcRequest>()
    private val capturedResumeInventorySyncRequests = mutableListOf<ResumeInventorySyncRpcRequest>()

    var inventorySyncPauseFailure: RuntimeException? = null

    override fun createFulfillmentRequest(
        request: CreateFulfillmentRequestRpcRequest,
    ): CreateFulfillmentRequestRpcResponse {
        if (shouldThrowException) {
            throw exceptionToThrow
        }
        requests.add(request)
        return CreateFulfillmentRequestRpcResponse()
    }

    override fun createBatchedFulfillmentRequest(
        request: CreateBatchedFulfillmentRequestRpcRequest,
    ): CreateBatchedFulfillmentRequestRpcResponse {
        onBatchedRequest()
        if (shouldThrowException) {
            throw exceptionToThrow
        }
        capturedBatchedRequests.add(request)
        return CreateBatchedFulfillmentRequestRpcResponse()
    }

    override fun filterBrandsWithFulfillmentConfigEnabled(
        request: FilterBrandsWithFulfillmentConfigEnabledRpcRequest,
    ): FilterBrandsWithFulfillmentConfigEnabledRpcResponse {
        val configuredFilterBrandsException = filterBrandsException
        if (configuredFilterBrandsException != null) {
            throw configuredFilterBrandsException
        }
        capturedFilterBrandsRequests.add(request)
        val enabledBrandTokens = if (configEnabledByDefault) request.brandTokens - disabledBrandTokens else listOf()
        return FilterBrandsWithFulfillmentConfigEnabledRpcResponse(enabledBrandTokens = enabledBrandTokens)
    }

    override fun validateFulfillmentRequestReady(
        request: ValidateFulfillmentRequestReadyRpcRequest,
    ): ValidateFulfillmentRequestReadyRpcResponse {
        val failure = validateFulfillmentRequestReadyFailure
        if (failure != null) {
            throw failure
        }
        val distinctProductOptionTokens = if (request.fulfillmentItems.isNotEmpty()) {
            request.fulfillmentItems.mapNotNull { it.productOptionToken }.distinct()
        } else {
            request.productOptionTokens.distinct()
        }
        val unmapped = distinctProductOptionTokens.filter { it in unmappedProductOptionTokens }
        return ValidateFulfillmentRequestReadyRpcResponse(
            isReady = unmapped.isEmpty(),
            unmappedProductOptionTokens = unmapped,
        )
    }

    override fun hasSubmittedInboundShipment(
        request: HasSubmittedInboundShipmentRpcRequest,
    ): HasSubmittedInboundShipmentRpcResponse {
        return HasSubmittedInboundShipmentRpcResponse(
            hasSubmittedInboundShipment = request.brandToken in brandTokensWithSubmittedInboundShipment,
        )
    }

    override fun getInboundShipmentSummary(
        request: GetInboundShipmentSummaryRpcRequest,
    ): GetInboundShipmentSummaryRpcResponse {
        val failure = inboundShipmentSummaryFailure
        if (failure != null) {
            throw failure
        }
        return inboundShipmentSummaryByBrandToken[request.brandToken]
            ?: GetInboundShipmentSummaryRpcResponse(inboundShipmentCount = 0)
    }

    override fun pauseInventorySync(request: PauseInventorySyncRpcRequest): PauseInventorySyncRpcResponse {
        val failure = inventorySyncPauseFailure
        if (failure != null) {
            throw failure
        }
        capturedPauseInventorySyncRequests.add(request)
        return PauseInventorySyncRpcResponse()
    }

    override fun resumeInventorySync(request: ResumeInventorySyncRpcRequest): ResumeInventorySyncRpcResponse {
        capturedResumeInventorySyncRequests.add(request)
        return ResumeInventorySyncRpcResponse()
    }

    fun getPauseInventorySyncRequests(): List<PauseInventorySyncRpcRequest> =
        capturedPauseInventorySyncRequests.toList()

    fun getResumeInventorySyncRequests(): List<ResumeInventorySyncRpcRequest> =
        capturedResumeInventorySyncRequests.toList()

    fun getRequests(): List<CreateFulfillmentRequestRpcRequest> = requests.toList()

    fun getBatchedRequests(): List<CreateBatchedFulfillmentRequestRpcRequest> = capturedBatchedRequests.toList()

    fun getFilterBrandsRequests(): List<FilterBrandsWithFulfillmentConfigEnabledRpcRequest> =
        capturedFilterBrandsRequests.toList()

    override fun reset() {
        requests.clear()
        capturedBatchedRequests.clear()
        capturedFilterBrandsRequests.clear()
        shouldThrowException = false
        exceptionToThrow = RuntimeException("Test exception")
        configEnabledByDefault = true
        disabledBrandTokens = setOf()
        filterBrandsException = null
        unmappedProductOptionTokens = setOf()
        validateFulfillmentRequestReadyFailure = null
        brandTokensWithSubmittedInboundShipment = setOf()
        inboundShipmentSummaryByBrandToken = mapOf()
        inboundShipmentSummaryFailure = null
        onBatchedRequest = {}
        capturedPauseInventorySyncRequests.clear()
        capturedResumeInventorySyncRequests.clear()
        inventorySyncPauseFailure = null
    }

    fun throwExceptionOnNextRequest(exception: Exception = RuntimeException("Test exception")) {
        shouldThrowException = true
        exceptionToThrow = exception
    }
}
