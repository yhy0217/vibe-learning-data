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
import com.faire.shipments.factory.DbShipmentFactory
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.CreateShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisCreateShipmentsBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CreateShipmentsRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbShipmentFactory: DbShipmentFactory,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val shipmentEventDataBuilder: ShipmentEventDataBuilder,
) : WebAction,
    ShippingRPCServiceApisCreateShipmentsBlockingServer {

    @BackendAccess
    @DoNotLogRequest
    override fun CreateShipments(
        request: CreateShipmentsRpcRequest,
    ): CreateShipmentsRpcResponse {
        // Route the brand-owned DbShippingShipment writes before any DB access in this scope. All
        // shipments in the request share request.brandOwnerToken.
        val brandOwnerToken = requireRequestNotNull(request.brandOwnerToken) {
            "brandOwnerToken is required"
        }.toToken<BRAND>()
        migratingEntityRouter.route(MainShippingDbMigrationConfiguration, brandOwnerToken)

        val (events, replicationEvents) = transactor.callPrimary { session ->
            val events = dbShipmentFactory.createShipments(session, request)
            events to shipmentEventDataBuilder.buildReplicationEvents(session, events.map { it.token })
        }
        return CreateShipmentsRpcResponse(
            shipmentEvents = shipmentEventDataBuilder.toShipmentEventData(events, replicationEvents),
        )
    }
}
