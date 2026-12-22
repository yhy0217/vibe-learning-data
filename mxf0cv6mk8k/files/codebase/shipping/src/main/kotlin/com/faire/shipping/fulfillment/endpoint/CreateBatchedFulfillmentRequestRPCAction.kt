package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequest
import com.faire.common.TokenType
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.fulfillment.service.FulfillmentItemParser
import com.faire.shipping.fulfillment.service.FulfillmentRequestService
import com.faire.shipping.fulfillment.service.FulfillmentRequestSourceResolver
import com.faire.shipping.proto.CreateBatchedFulfillmentRequestRpcRequest
import com.faire.shipping.proto.CreateBatchedFulfillmentRequestRpcResponse
import com.faire.shipping.proto.FulfillmentRPCServiceApisCreateBatchedFulfillmentRequestBlockingServer
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
internal class CreateBatchedFulfillmentRequestRPCAction @Inject constructor(
    private val fulfillmentRequestService: FulfillmentRequestService,
) : WebAction, FulfillmentRPCServiceApisCreateBatchedFulfillmentRequestBlockingServer {

    @BackendAccess
    @EnableInputValidation
    @LogResponse
    @DoNotLogRequest
    override fun CreateBatchedFulfillmentRequest(
        request: CreateBatchedFulfillmentRequestRpcRequest,
    ): CreateBatchedFulfillmentRequestRpcResponse {
        val fulfillmentOrderToken = request.fulfillmentOrderToken!!.toToken<TokenType.FULFILLMENT_ORDER>()
        requireRequest(
            FulfillmentRequestSourceResolver.isBatchedFulfillmentOrder(request.sourceOrderReferenceId, fulfillmentOrderToken),
        ) {
            "sourceOrderReferenceId must equal fulfillmentOrderToken for batched requests"
        }

        val shippingAddressToken = request.shippingAddressToken!!.toToken<TokenType.ADDRESS>()
        val startFulfillmentAt = request.startFulfillmentAt!!.toDateTime()
        val parsedFulfillmentItems = FulfillmentItemParser.parse(request.fulfillmentItems)

        fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = startFulfillmentAt,
            totalOrderValue = request.totalOrderValue!!,
            fulfillmentItems = parsedFulfillmentItems,
            sourceOrderReferenceId = request.sourceOrderReferenceId,
            recipientName = request.recipientName,
            orderTags = request.orderTags,
        )

        return CreateBatchedFulfillmentRequestRpcResponse()
    }
}
