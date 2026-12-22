package com.faire.shipping.trackers.actions

import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.factory.ShipmentTrackingServiceFactory
import com.faire.shipping.proto.ShippingRPCServiceApisTestingTrackingCodesBlockingServer
import com.faire.shipping.proto.TestingTrackingCodesRpcRequest
import com.faire.shipping.proto.TestingTrackingCodesRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class IsTestTrackingCodesRPCAction @Inject constructor(
    private val shipmentTrackingServiceFactory: ShipmentTrackingServiceFactory,
) : WebAction, ShippingRPCServiceApisTestingTrackingCodesBlockingServer {

    @BackendAccess
    @LogResponse
    @LogRequest
    override fun TestingTrackingCodes(
        request: TestingTrackingCodesRpcRequest,
    ): TestingTrackingCodesRpcResponse {
        val shipmentTrackingService = shipmentTrackingServiceFactory.getShipmentTrackingService(
            shipmentCarrier = ShipmentCarrier.fromShipmentTrackingCarrier(request.shipmentCarrier),
        )

        return TestingTrackingCodesRpcResponse(
            shipmentTrackingService?.testTrackingCodes(request.trackingCodes) ?: listOf(),
        )
    }
}
