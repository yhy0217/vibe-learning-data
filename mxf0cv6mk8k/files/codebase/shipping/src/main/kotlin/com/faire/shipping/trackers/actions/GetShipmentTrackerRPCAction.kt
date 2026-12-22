package com.faire.shipping.trackers.actions

import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.factory.ShipmentTrackingServiceFactory
import com.faire.shipping.proto.GetShipmentTrackerRpcRequest
import com.faire.shipping.proto.GetShipmentTrackerRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetTrackerByTrackingIdBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetShipmentTrackerRPCAction @Inject constructor(
    private val shipmentTrackingServiceFactory: ShipmentTrackingServiceFactory,
) : WebAction, ShippingRPCServiceApisGetTrackerByTrackingIdBlockingServer {

    @BackendAccess
    @LogResponse
    @LogRequest
    @EndpointPriority(Priority.CRITICAL)
    override fun GetTrackerByTrackingId(
        request: GetShipmentTrackerRpcRequest,
    ): GetShipmentTrackerRpcResponse {
        val shipmentTrackingService = shipmentTrackingServiceFactory.getShipmentTrackingService(
            shipmentCarrier = ShipmentCarrier.fromShipmentTrackingCarrier(request.shipmentCarrier),
        )

        return GetShipmentTrackerRpcResponse(
            request.vendorTrackerId?.let {
                shipmentTrackingService?.getTracker(request.shipmentCarrier, it)
            },
        )
    }
}
