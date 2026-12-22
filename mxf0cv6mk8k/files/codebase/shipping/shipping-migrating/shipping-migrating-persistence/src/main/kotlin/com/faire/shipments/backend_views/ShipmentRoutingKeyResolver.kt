package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DualDatabaseRoutingKeyResolver
import com.faire.persistence.ReadSession
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UNRESOLVED_OWNER_ROUTING_TOKEN
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the Main-shipping routing key for inbound `Token<SHIPMENT>`s. Always returns a key per
 * input: the resolved owner, or [UNRESOLVED_OWNER_ROUTING_TOKEN] when absent from the dual-DB probe.
 */
@Singleton
class ShipmentRoutingKeyResolver @Inject constructor() :
    DualDatabaseRoutingKeyResolver<Token<SHIPMENT>, Token<*>>() {
    override val productArea: ProductArea = ProductArea.SHIPPING

    override val probeFailureInvariantKeyPrefix: String = "shipment-routing-key-resolver"
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration

    override fun query(session: ReadSession, inputs: List<Token<SHIPMENT>>): Map<Token<SHIPMENT>, Token<*>> =
        MigratingShipmentViewQueries.findOwnerByShipmentTokens(session, inputs)

    fun resolveOwnerTokens(shipmentTokens: List<Token<SHIPMENT>>): Map<Token<SHIPMENT>, Token<*>> {
        val resolved = resolve(shipmentTokens)
        return shipmentTokens.associateWith { resolved[it] ?: UNRESOLVED_OWNER_ROUTING_TOKEN }
    }

    fun resolveOwnerToken(shipmentToken: Token<SHIPMENT>): Token<*> =
        resolveOwnerTokens(listOf(shipmentToken)).getValue(shipmentToken)
}
