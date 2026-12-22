package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentSummaryReader
import com.faire.shipping.proto.FulfillmentRPCServiceApisGetInboundShipmentSummaryBlockingServer
import com.faire.shipping.proto.GetInboundShipmentSummaryRpcRequest
import com.faire.shipping.proto.GetInboundShipmentSummaryRpcResponse
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@OperationalDoc(
    purpose = """
        Counts a brand's inbound shipments in the requested statuses and returns their earliest and latest expected
        arrival dates. Orders uses it to tell Fulfilled by Faire brands that a brand-fulfilled preorder or scheduled
        order may switch to Faire once pending inbound stock arrives.
    """,
    failureImpact = """
        Callers cannot show the brand's pending inbound shipments, so the brand portal loses that context on the
        order page. Orders and inbound shipments are not changed.
    """,
)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
@Singleton
internal class GetInboundShipmentSummaryRPCAction @Inject constructor(
    private val fulfillmentInboundShipmentSummaryReader: FulfillmentInboundShipmentSummaryReader,
) : WebAction, FulfillmentRPCServiceApisGetInboundShipmentSummaryBlockingServer {

    @BackendAccess
    @EnableInputValidation
    @DoNotLogRequest
    override fun GetInboundShipmentSummary(
        request: GetInboundShipmentSummaryRpcRequest,
    ): GetInboundShipmentSummaryRpcResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken must not be null" }.toToken<BRAND>()
        return fulfillmentInboundShipmentSummaryReader.read(brandToken, request.statuses)
    }
}
