package com.faire.shipping.shipments.actions

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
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
import com.faire.shipments.factory.BuybackShipmentBuyer
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcRequest
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class BuyAndCreateBuybackShipmentsRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val buybackShipmentBuyer: BuybackShipmentBuyer,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val shipmentEventDataBuilder: ShipmentEventDataBuilder,
) : WebAction,
    ShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer {

    @BackendAccess
    @Deadline(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS)
    @EndpointPriority(Priority.CRITICAL)
    @DoNotLogRequest
    override fun BuyAndCreateBuybackShipments(
        request: BuyAndCreateBuybackShipmentsRpcRequest,
    ): BuyAndCreateBuybackShipmentsRpcResponse {
        val brandOwnerToken = requireRequestNotNull(request.brandOwnerToken) {
            "brandOwnerToken is required"
        }.toToken<BRAND>()
        migratingEntityRouter.route(MainShippingDbMigrationConfiguration, brandOwnerToken)

        val boughtShipments = buybackShipmentBuyer.buyEasyPostShipments(request)

        val (events, replicationEvents) = transactor.callPrimary { session ->
            val events = buybackShipmentBuyer.createShipmentsForBoughtShipments(session, request, boughtShipments)
            events to shipmentEventDataBuilder.buildReplicationEvents(session, events.map { it.token })
        }

        return BuyAndCreateBuybackShipmentsRpcResponse(
            shipmentEvents = shipmentEventDataBuilder.toShipmentEventData(events, replicationEvents),
        )
    }
}
