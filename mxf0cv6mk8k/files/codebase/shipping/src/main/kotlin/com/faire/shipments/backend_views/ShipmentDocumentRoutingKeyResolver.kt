package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DualDatabaseRoutingKeyResolver
import com.faire.persistence.ReadSession
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipments.ShipmentDocumentQueries
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UNRESOLVED_OWNER_ROUTING_TOKEN
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the Main-shipping routing key for `Token<SHIPMENT_DOCUMENT>`s via each document's batch
 * brand order. Always returns a key per input: the resolved owner, or
 * [UNRESOLVED_OWNER_ROUTING_TOKEN] when absent from the dual-DB probe.
 */
@Singleton
internal class ShipmentDocumentRoutingKeyResolver @Inject constructor() :
    DualDatabaseRoutingKeyResolver<Token<SHIPMENT_DOCUMENT>, Token<*>>() {
    override val productArea: ProductArea = ProductArea.SHIPPING

    override val probeFailureInvariantKeyPrefix: String = "shipment-document-routing-key-resolver"
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration

    override fun query(
        session: ReadSession,
        inputs: List<Token<SHIPMENT_DOCUMENT>>,
    ): Map<Token<SHIPMENT_DOCUMENT>, Token<*>> {
        val brandOrderByDocument = ShipmentDocumentQueries.findBrandOrderTokensByTokens(session, inputs)
        val brandByBrandOrder = ShippingBrandOrderViewQueries
            .findByTokens(session, brandOrderByDocument.values.distinct())
            .associate { it.token to it.brandToken }
        return brandOrderByDocument.mapNotNull { (documentToken, brandOrderToken) ->
            brandByBrandOrder[brandOrderToken]?.let { documentToken to it }
        }.toMap()
    }

    fun resolveOwnerTokens(
        shipmentDocumentTokens: List<Token<SHIPMENT_DOCUMENT>>,
    ): Map<Token<SHIPMENT_DOCUMENT>, Token<*>> {
        val resolved = resolve(shipmentDocumentTokens)
        return shipmentDocumentTokens.associateWith { resolved[it] ?: UNRESOLVED_OWNER_ROUTING_TOKEN }
    }
}
