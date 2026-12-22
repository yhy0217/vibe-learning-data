package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DualDatabaseRoutingKeyResolver
import com.faire.persistence.ReadSession
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UNRESOLVED_OWNER_ROUTING_TOKEN
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves every Main-shipping routing key for shipments identified by EasyPost tracker id, for
 * ingresses that hold only `easyPostTrackerId`s. Always returns owners per id: resolved owners, or
 * [UNRESOLVED_OWNER_ROUTING_TOKEN] when absent from the dual-DB probe.
 *
 * A shipment row does not always carry the tracker id (the tracker row is written synchronously
 * while the shipment's `easyPostTrackerId` is set later via replication), so ids the shipment can't
 * resolve fall back to the shipment-trackers table, mirroring the ingress's own fallback.
 */
@Singleton
internal class ShipmentByEasyPostTrackerIdRoutingKeyResolver @Inject constructor() :
    DualDatabaseRoutingKeyResolver<String, Set<Token<*>>>() {
    override val productArea: ProductArea = ProductArea.SHIPPING

    override val probeFailureInvariantKeyPrefix: String = "shipment-by-easypost-tracker-id-routing-key-resolver"
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration

    override fun query(session: ReadSession, inputs: List<String>): Map<String, Set<Token<*>>> {
        val ownersFromShipments = ShippingShipmentQueries.findOwnersByEasyPostTrackerIds(session, inputs)
        val missing = inputs.filter { it !in ownersFromShipments }
        if (missing.isEmpty()) return ownersFromShipments

        val shipmentTokensByTrackerId = ShipmentTrackerQueries.findShipmentTokensByVendorTrackerIds(session, missing)
        val ownerByShipmentToken = ShippingShipmentQueries.findOwnerByShipmentTokens(
            session,
            shipmentTokensByTrackerId.values.flatten().distinct(),
        )
        val ownersFromTracker = shipmentTokensByTrackerId.mapValues { (_, shipmentTokens) ->
            shipmentTokens.mapNotNullToSet { ownerByShipmentToken[it] }
        }.filterValues { it.isNotEmpty() }
        return ownersFromShipments + ownersFromTracker
    }

    fun resolveOwnerTokensByEasyPostTrackerIds(easyPostTrackerIds: List<String>): Map<String, Set<Token<*>>> {
        val resolved = resolve(easyPostTrackerIds)
        return easyPostTrackerIds.associateWith { trackerId ->
            resolved[trackerId]?.takeIf { it.isNotEmpty() } ?: setOf(UNRESOLVED_OWNER_ROUTING_TOKEN)
        }
    }
}
