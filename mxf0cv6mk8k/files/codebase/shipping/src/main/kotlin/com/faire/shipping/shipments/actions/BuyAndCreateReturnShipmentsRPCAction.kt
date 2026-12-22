package com.faire.shipping.shipments.actions

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.MigratingEntityRouter
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipments.factory.ReturnShipmentBuyer
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcRequest
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class BuyAndCreateReturnShipmentsRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val returnShipmentBuyer: ReturnShipmentBuyer,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val shipmentEventDataBuilder: ShipmentEventDataBuilder,
) : WebAction,
    ShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer {

    @BackendAccess
    @Deadline(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS)
    @EndpointPriority(Priority.CRITICAL)
    @DoNotLogRequest
    override fun BuyAndCreateReturnShipments(
        request: BuyAndCreateReturnShipmentsRpcRequest,
    ): BuyAndCreateReturnShipmentsRpcResponse {
        val retailerToken = requireRequestNotNull(request.retailerToken) {
            "retailerToken is required"
        }.toToken<RETAILER>()
        migratingEntityRouter.route(MainShippingDbMigrationConfiguration, retailerToken)

        // Vendor (EasyPost) calls happen outside the database transaction.
        val boughtShipments = returnShipmentBuyer.buyEasyPostShipments(request)

        val (events, replicationEvents) = transactor.callPrimary { session ->
            val events = returnShipmentBuyer.createShipmentsForBoughtShipments(session, request, boughtShipments)
            events to shipmentEventDataBuilder.buildReplicationEvents(session, events.map { it.token })
        }

        return BuyAndCreateReturnShipmentsRpcResponse(
            shipmentEvents = shipmentEventDataBuilder.toShipmentEventData(events, replicationEvents),
        )
    }
}
