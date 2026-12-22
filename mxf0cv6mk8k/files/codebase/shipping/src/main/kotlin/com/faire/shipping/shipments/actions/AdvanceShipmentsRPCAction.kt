package com.faire.shipping.shipments.actions

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipments.shipment_updates.ShipmentAdvancer
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.AdvanceShipmentsRpcRequest
import com.faire.shipping.proto.AdvanceShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisAdvanceShipmentsBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * Batched RPC entry point that advances one or more shipments through the
 * [com.faire.shipments.ShipmentStateMachine].
 */
@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class AdvanceShipmentsRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipmentAdvancer: ShipmentAdvancer,
    private val wireAdapter: WireAdapter,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
    private val shipmentEventDataBuilder: ShipmentEventDataBuilder,
) : WebAction,
    ShippingRPCServiceApisAdvanceShipmentsBlockingServer {

    @BackendAccess
    @LogRequest
    override fun AdvanceShipments(request: AdvanceShipmentsRpcRequest): AdvanceShipmentsRpcResponse {
        val shipmentsWithTokens = request.shipments.map { shipmentToAdvance ->
            shipmentToAdvance to requireRequestNotNull(shipmentToAdvance.shipmentToken) {
                "shipmentToken is required"
            }.toToken<SHIPMENT>()
        }

        val eventsAndReplicationEvents = shipmentOwnerRouter.mapEachShipmentOwnerBucket(
            shipmentsWithTokens,
            { (_, shipmentToken) -> shipmentToken },
        ) { bucket ->
            transactor.callPrimary { session ->
                val dbShipmentsByToken = ShippingShipmentQueries
                    .findAllByTokens(
                        session = session,
                        tokens = bucket.map { (_, shipmentToken) -> shipmentToken },
                    ).associateBy { it.token }

                val events = bucket.map { (shipmentToAdvance, shipmentToken) ->
                    val dbShipment = dbShipmentsByToken.getValue(shipmentToken)
                    shipmentAdvancer.advance(session, dbShipment, shipmentToAdvance)
                    dbShipment.getEvent(wireAdapter)
                }
                events to shipmentEventDataBuilder.buildReplicationEvents(session, dbShipmentsByToken.keys)
            }
        }

        return AdvanceShipmentsRpcResponse(
            shipmentEvents = shipmentEventDataBuilder.toShipmentEventData(
                events = eventsAndReplicationEvents.flatMap { (events, _) -> events },
                replicationEvents = eventsAndReplicationEvents.flatMap { (_, replicationEvents) -> replicationEvents },
            ),
        )
    }
}
