package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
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
import com.faire.shipping.proto.CreateFulfillmentRequestRpcRequest
import com.faire.shipping.proto.CreateFulfillmentRequestRpcResponse
import com.faire.shipping.proto.FulfillmentRPCServiceApisCreateFulfillmentRequestBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
internal class CreateFulfillmentRequestRPCAction @Inject constructor(
    private val fulfillmentRequestService: FulfillmentRequestService,
) : WebAction, FulfillmentRPCServiceApisCreateFulfillmentRequestBlockingServer {

    @BackendAccess
    @LogResponse
    @DoNotLogRequest
    override fun CreateFulfillmentRequest(
        request: CreateFulfillmentRequestRpcRequest,
    ): CreateFulfillmentRequestRpcResponse {
        validateRequest(request)

        val fulfillmentOrderToken = request.fulfillmentOrderToken!!.toToken<TokenType.FULFILLMENT_ORDER>()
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

        return CreateFulfillmentRequestRpcResponse()
    }

    private fun validateRequest(request: CreateFulfillmentRequestRpcRequest) {
        requireRequestNotNull(request.fulfillmentOrderToken) { "fulfillmentOrderToken must not be null" }
        requireRequestNotNull(request.startFulfillmentAt) { "startFulfillmentAt must not be null" }
        requireRequestNotNull(request.totalOrderValue) { "totalOrderValue must not be null" }
        requireRequestNotNull(request.fulfillmentItems) { "fulfillmentItems must not be null" }
        requireRequestNotNull(request.shippingAddressToken) { "shippingAddressToken must not be null" }
        requireRequest(
            !FulfillmentRequestSourceResolver.isFulfillmentOrderReference(request.sourceOrderReferenceId),
        ) {
            "sourceOrderReferenceId must not be a fulfillment order token on the brand create path"
        }
    }
}
