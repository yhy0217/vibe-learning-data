package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DualDatabaseRoutingKeyResolver
import com.faire.persistence.ReadSession
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UNRESOLVED_OWNER_ROUTING_TOKEN
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the Main-shipping routing key for shipments identified by EasyPost shipment id, for
 * ingresses that hold only `easyPostShipmentId`s. Always returns a key per id: the resolved owner,
 * or [UNRESOLVED_OWNER_ROUTING_TOKEN] when absent from the dual-DB probe.
 */
@Singleton
internal class ShipmentByEasyPostIdRoutingKeyResolver @Inject constructor() :
    DualDatabaseRoutingKeyResolver<String, Token<*>>() {
    override val productArea: ProductArea = ProductArea.SHIPPING

    override val probeFailureInvariantKeyPrefix: String = "shipment-by-easypost-id-routing-key-resolver"
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration

    override fun query(session: ReadSession, inputs: List<String>): Map<String, Token<*>> =
        ShippingShipmentQueries.findOwnerByEasyPostShipmentIds(session, inputs)

    fun resolveOwnerTokensByEasyPostShipmentIds(easyPostShipmentIds: List<String>): Map<String, Token<*>> {
        val resolved = resolve(easyPostShipmentIds)
        return easyPostShipmentIds.associateWith { resolved[it] ?: UNRESOLVED_OWNER_ROUTING_TOKEN }
    }
}
