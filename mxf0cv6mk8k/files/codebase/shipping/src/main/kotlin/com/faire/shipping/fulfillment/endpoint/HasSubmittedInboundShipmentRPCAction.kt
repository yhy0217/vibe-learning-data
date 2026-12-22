package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentSubmissionChecker
import com.faire.shipping.proto.FulfillmentRPCServiceApisHasSubmittedInboundShipmentBlockingServer
import com.faire.shipping.proto.HasSubmittedInboundShipmentRpcRequest
import com.faire.shipping.proto.HasSubmittedInboundShipmentRpcResponse
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
@Singleton
internal class HasSubmittedInboundShipmentRPCAction @Inject constructor(
    private val fulfillmentInboundShipmentSubmissionChecker: FulfillmentInboundShipmentSubmissionChecker,
) : WebAction, FulfillmentRPCServiceApisHasSubmittedInboundShipmentBlockingServer {

    @BackendAccess
    @EnableInputValidation
    @DoNotLogRequest
    override fun HasSubmittedInboundShipment(
        request: HasSubmittedInboundShipmentRpcRequest,
    ): HasSubmittedInboundShipmentRpcResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken must not be null" }.toToken<BRAND>()
        return HasSubmittedInboundShipmentRpcResponse(
            hasSubmittedInboundShipment = fulfillmentInboundShipmentSubmissionChecker.hasSubmittedInboundShipment(
                brandToken,
            ),
        )
    }
}
