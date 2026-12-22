package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequest
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.fulfillment.service.FulfillmentItemParser
import com.faire.shipping.fulfillment.service.FulfillmentRequestService
import com.faire.shipping.proto.FulfillmentRPCServiceApisValidateFulfillmentRequestReadyBlockingServer
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.ValidateFulfillmentRequestReadyRpcRequest
import com.faire.shipping.proto.ValidateFulfillmentRequestReadyRpcResponse
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
internal class ValidateFulfillmentRequestReadyRPCAction @Inject constructor(
    private val fulfillmentRequestService: FulfillmentRequestService,
) : WebAction, FulfillmentRPCServiceApisValidateFulfillmentRequestReadyBlockingServer {

    @BackendAccess
    @EnableInputValidation
    @LogResponse
    @LogRequest
    override fun ValidateFulfillmentRequestReady(
        request: ValidateFulfillmentRequestReadyRpcRequest,
    ): ValidateFulfillmentRequestReadyRpcResponse {
        requireRequest(
            request.productOptionTokens.isNotEmpty() || request.fulfillmentItems.isNotEmpty(),
        ) {
            "Either productOptionTokens or fulfillmentItems must not be empty"
        }
        requireRequest(
            !(request.productOptionTokens.isNotEmpty() && request.fulfillmentItems.isNotEmpty()),
        ) {
            "Cannot specify both productOptionTokens and fulfillmentItems"
        }
        requireRequest(request.fulfillmentVendor != FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN) {
            "fulfillmentVendor must not be UNKNOWN"
        }

        val fulfillmentVendor = request.fulfillmentVendor ?: FulfillmentVendor.SHIPBOB
        val unmappedProductOptionTokens = if (request.fulfillmentItems.isNotEmpty()) {
            fulfillmentRequestService.findUnmappedProductOptionTokensForItems(
                fulfillmentItems = FulfillmentItemParser.parse(request.fulfillmentItems),
                fulfillmentVendor = fulfillmentVendor,
            )
        } else {
            fulfillmentRequestService.findUnmappedProductOptionTokens(
                productOptionTokens = request.productOptionTokens.map { it.toToken<PRODUCT_OPTION>() },
                fulfillmentVendor = fulfillmentVendor,
            )
        }

        return ValidateFulfillmentRequestReadyRpcResponse(
            isReady = unmappedProductOptionTokens.isEmpty(),
            unmappedProductOptionTokens = unmappedProductOptionTokens.map { it.id },
        )
    }
}
