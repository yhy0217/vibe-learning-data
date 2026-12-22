package com.faire.shipping.shipments.actions

import com.faire.api.requireRequest
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.ProcessReturnShipmentRpcRequest
import com.faire.shipping.proto.ProcessReturnShipmentRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisProcessReturnShipmentBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class ProcessReturnShipmentRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction,
    ShippingRPCServiceApisProcessReturnShipmentBlockingServer {

    @BackendAccess
    @LogRequest
    override fun ProcessReturnShipment(
        request: ProcessReturnShipmentRpcRequest,
    ): ProcessReturnShipmentRpcResponse {
        val shipmentTokens = request.shipmentTokens.map { it.toToken<SHIPMENT>() }
        requireRequest(shipmentTokens.isNotEmpty()) { "shipmentTokens must not be empty" }

        shipmentOwnerRouter.forEachShipmentOwnerBucket(shipmentTokens, { it }) { bucket ->
            transactor.callPrimary { session ->
                val dbShipments = ShippingShipmentQueries.findByTokens(session, bucket)
                requireRequest(dbShipments.size == bucket.size) {
                    "One or more shipment tokens were not found"
                }
                val now = clock.currentDateTime()
                for (dbShipment in dbShipments) {
                    dbShipment.returnProcessedAt = now
                    session.update(dbShipment)
                }
            }
        }

        return ProcessReturnShipmentRpcResponse()
    }
}
