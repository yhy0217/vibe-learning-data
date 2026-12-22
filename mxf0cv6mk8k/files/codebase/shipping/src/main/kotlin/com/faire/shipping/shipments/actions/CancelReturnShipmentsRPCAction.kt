package com.faire.shipping.shipments.actions

import com.faire.api.ApiException
import com.faire.api.requireRequest
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentCancellationService
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.CancelReturnShipmentsRpcRequest
import com.faire.shipping.proto.CancelReturnShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisCancelReturnShipmentsBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CancelReturnShipmentsRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipmentCancellationService: ShipmentCancellationService,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction,
    ShippingRPCServiceApisCancelReturnShipmentsBlockingServer {

    @BackendAccess
    @LogRequest
    override fun CancelReturnShipments(request: CancelReturnShipmentsRpcRequest): CancelReturnShipmentsRpcResponse {
        val shipmentTokens = request.shipmentTokens.map { it.toToken<SHIPMENT>() }
        requireRequest(shipmentTokens.isNotEmpty()) { "shipmentTokens must not be empty" }

        shipmentOwnerRouter.routeByShipmentOwners(shipmentTokens)

        transactor.callPrimary { session ->
            val dbShipments = ShippingShipmentQueries.findByTokens(session, shipmentTokens)
            requireRequest(dbShipments.size == shipmentTokens.size) {
                "One or more shipment tokens were not found"
            }
            requireRequest(dbShipments.all { it.retailerOwnerToken() != null }) {
                "Only retailer-owned return shipments can be cancelled"
            }
            val pendingShipments = dbShipments.filter { it.cancelledAt == null }
            if (!pendingShipments.all { it.canBeCancelled(allowShipmentsThatNeverShipped = false) }) {
                throw ApiException.preconditionFailed("Shipment is in transit, cancellation is no longer allowed")
            }
            shipmentCancellationService.cancelShipments(session = session, shipments = pendingShipments)
        }

        return CancelReturnShipmentsRpcResponse()
    }
}
