package com.faire.shipping.shipments.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.proto.ShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer
import com.faire.shipping.proto.UpdateShipmentTrackingRpcRequest
import com.faire.shipping.proto.UpdateShipmentTrackingRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class UpdateShipmentTrackingRPCAction @Inject constructor(
    private val shipmentUpdater: ShipmentUpdater,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
    private val shipmentEventDataBuilder: ShipmentEventDataBuilder,
) : WebAction,
    ShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer {

    @BackendAccess
    @LogRequest
    override fun UpdateShipmentTrackingBackendRequest(
        request: UpdateShipmentTrackingRpcRequest,
    ): UpdateShipmentTrackingRpcResponse {
        val shipmentTokens = request.shipments.map {
            it.token?.toToken<SHIPMENT>() ?: throw badRequest("Shipment token is required")
        }
        shipmentOwnerRouter.routeByShipmentOwners(shipmentTokens)
        val shipmentEvents = shipmentUpdater.updateShipmentTracking(request.shipments)
        return UpdateShipmentTrackingRpcResponse(
            shipmentEvents = shipmentEventDataBuilder.loadShipmentEventData(shipmentEvents),
        )
    }
}
