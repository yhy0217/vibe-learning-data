package com.faire.shipping.shipments.actions

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipping.proto.ShippingRPCServiceApisUpdateEndShipperAddressBlockingServer
import com.faire.shipping.proto.UpdateEndShipperAddressRpcRequest
import com.faire.shipping.proto.UpdateEndShipperAddressRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class UpdateEndShipperAddressRPCAction @Inject constructor(
    private val endShipperAddressUpdater: EndShipperAddressUpdater,
) : WebAction, ShippingRPCServiceApisUpdateEndShipperAddressBlockingServer {

    @BackendAccess
    @DoNotLogRequest
    @EndpointPriority(Priority.CRITICAL)
    override fun UpdateEndShipperAddress(
        request: UpdateEndShipperAddressRpcRequest,
    ): UpdateEndShipperAddressRpcResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken is required" }.toToken<BRAND>()
        val address = requireRequestNotNull(request.address) { "address is required" }

        endShipperAddressUpdater.updateEndShipperAddress(brandToken, address)

        return UpdateEndShipperAddressRpcResponse()
    }
}
