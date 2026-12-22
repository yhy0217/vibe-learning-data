package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DualDatabaseRoutingKeyResolver
import com.faire.persistence.ReadSession
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UNRESOLVED_OWNER_ROUTING_TOKEN
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Locale

/** A Sapient tracking update's identifiers: a Royal Mail tracking code and a vendor shipment id. */
data class ShipmentTrackingIdentifiers(val trackingCode: String?, val vendorShipmentId: String?)

/**
 * Resolves the Main-shipping routing key for inbound Sapient tracking updates that carry only a
 * Royal Mail tracking code and a vendor shipment id, mirroring how the Sapient tracker job locates
 * the shipments it writes: prefer the tracking-code match, fall back to the vendor-shipment-id
 * match. Always returns a key per input: the resolved owner, or [UNRESOLVED_OWNER_ROUTING_TOKEN]
 * when absent from the dual-DB probe (or when the match is missing / spans more than one owner).
 */
@Singleton
class ShipmentTrackingOwnerResolver @Inject internal constructor(
    private val clock: Clock,
) : DualDatabaseRoutingKeyResolver<ShipmentTrackingIdentifiers, Token<*>>() {
    override val productArea: ProductArea = ProductArea.SHIPPING

    override val probeFailureInvariantKeyPrefix: String = "shipment-tracking-owner-resolver"
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration

    override fun query(
        session: ReadSession,
        inputs: List<ShipmentTrackingIdentifiers>,
    ): Map<ShipmentTrackingIdentifiers, Token<*>> {
        val ownersByTrackingCode = ownersByTrackingCode(session, inputs.mapNotNull { it.trackingCode }.distinct())
        val ownersByVendorShipmentId =
            ownersByVendorShipmentId(session, inputs.mapNotNull { it.vendorShipmentId }.distinct())
        return inputs.mapNotNull { identifiers ->
            val trackingOwners = identifiers.trackingCode?.let { ownersByTrackingCode[normalize(it)] }.orEmpty()
            val owners = trackingOwners.ifEmpty {
                identifiers.vendorShipmentId?.let { ownersByVendorShipmentId[normalize(it)] }.orEmpty()
            }
            owners.singleOrNull()?.let { identifiers to it }
        }.toMap()
    }

    fun resolveOwnerTokens(
        identifiers: List<ShipmentTrackingIdentifiers>,
    ): Map<ShipmentTrackingIdentifiers, Token<*>> {
        val resolved = resolve(identifiers)
        return identifiers.associateWith { resolved[it] ?: UNRESOLVED_OWNER_ROUTING_TOKEN }
    }

    private fun ownersByTrackingCode(session: ReadSession, trackingCodes: List<String>): Map<String, Set<Token<*>>> {
        if (trackingCodes.isEmpty()) return mapOf()
        return ShippingShipmentQueries
            .findRoyalmailShipmentsByTrackingCodes(session, trackingCodes, clock.currentDateTime())
            .ownerSetsBy({ it.trackingCode }, { it.ownerToken() })
    }

    private fun ownersByVendorShipmentId(
        session: ReadSession,
        vendorShipmentIds: List<String>,
    ): Map<String, Set<Token<*>>> {
        if (vendorShipmentIds.isEmpty()) return mapOf()
        return ShipmentTrackerQueries
            .findByVendorShipmentIds(session, vendorShipmentIds)
            .ownerSetsBy({ it.vendorShipmentId }, { it.shipment.ownerToken() })
    }

    private fun <T> Collection<T>.ownerSetsBy(
        identifierOf: (T) -> String?,
        ownerOf: (T) -> Token<*>?,
    ): Map<String, Set<Token<*>>> =
        mapNotNull { item ->
            val identifier = identifierOf(item) ?: return@mapNotNull null
            val owner = ownerOf(item) ?: return@mapNotNull null
            normalize(identifier) to owner
        }.groupBy({ it.first }, { it.second }).mapValues { (_, owners) -> owners.toSet() }

    private fun normalize(identifier: String): String = identifier.uppercase(Locale.ROOT)
}
