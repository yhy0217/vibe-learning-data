package com.faire.shipping.shipments.actions

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipments.actions.definitions.client.toUpdateShipmentsRpcResponse
import com.faire.shipments.factory.DbShipmentFactory
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.proto.ShippingRPCServiceApisUpdateShipmentsBlockingServer
import com.faire.shipping.proto.UpdateShipmentsRpcRequest
import com.faire.shipping.proto.UpdateShipmentsRpcResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class UpdateShipmentsRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbShipmentFactory: DbShipmentFactory,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
    private val shipmentEventDataBuilder: ShipmentEventDataBuilder,
    private val gson: Gson,
) : WebAction,
    ShippingRPCServiceApisUpdateShipmentsBlockingServer {

    @BackendAccess
    @DoNotLogRequest
    override fun UpdateShipments(
        request: UpdateShipmentsRpcRequest,
    ): UpdateShipmentsRpcResponse {
        val resultsAndReplicationEvents = shipmentOwnerRouter.mapEachShipmentOwnerBucket(
            request.shipments,
            { requireRequestNotNull(it.shipmentToken) { "shipmentToken is required" }.toToken<SHIPMENT>() },
        ) { bucket ->
            transactor.callPrimary { session ->
                val results = dbShipmentFactory.updateShipments(session, request.copy(shipments = bucket))
                results to shipmentEventDataBuilder.buildReplicationEvents(session, results.map { it.event.token })
            }
        }
        val results = resultsAndReplicationEvents.flatMap { (results, _) -> results }
        val replicatedEvents = shipmentEventDataBuilder.applyReplicationEvents(
            events = results.map { it.event },
            replicationEvents = resultsAndReplicationEvents.flatMap { (_, replicationEvents) -> replicationEvents },
        )

        return results
            .zip(replicatedEvents) { result, replicatedEvent -> result.copy(event = replicatedEvent) }
            .toUpdateShipmentsRpcResponse(gson)
    }
}
