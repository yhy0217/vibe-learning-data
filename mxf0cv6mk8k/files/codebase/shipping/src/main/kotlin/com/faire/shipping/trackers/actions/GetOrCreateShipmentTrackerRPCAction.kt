package com.faire.shipping.trackers.actions

import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.factory.ShipmentTrackingServiceFactory
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetOrCreateTrackerBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetOrCreateShipmentTrackerRPCAction @Inject constructor(
    private val shipmentTrackingServiceFactory: ShipmentTrackingServiceFactory,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction, ShippingRPCServiceApisGetOrCreateTrackerBlockingServer {

    @BackendAccess
    @LogResponse
    @LogRequest
    @EndpointPriority(Priority.CRITICAL)
    override fun GetOrCreateTracker(
        request: GetOrCreateShipmentTrackerRpcRequest,
    ): GetOrCreateShipmentTrackerRpcResponse {
        val shipmentToken = request.shipmentTrackingData?.shipmentToken
        if (shipmentToken != null) {
            shipmentOwnerRouter.routeByShipmentOwner(shipmentToken.toToken<SHIPMENT>())
        }

        val shipmentTrackingService = shipmentTrackingServiceFactory.getShipmentTrackingService(
            shipmentCarrier = ShipmentCarrier.fromShipmentTrackingCarrier(request.shipmentCarrier),
        )

        return GetOrCreateShipmentTrackerRpcResponse(
            tracker = request.shipmentTrackingData?.let {
                shipmentTrackingService?.getOrCreateTracker(it)
            },
        )
    }
}
