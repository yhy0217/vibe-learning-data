package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipments.backend_views.ShipmentDocumentRoutingKeyResolver
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** [OwnerBucketRouter] for `Token<SHIPMENT_DOCUMENT>` ingresses, routing by each document's owner. */
@Singleton
internal class ShipmentDocumentOwnerRouter @Inject constructor(
    private val shipmentDocumentRoutingKeyResolver: ShipmentDocumentRoutingKeyResolver,
) : OwnerBucketRouter<Token<*>>() {
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration
    override val unresolvedOwnerInvariantKey: String = "shipment-document-owner-unresolved"
    override val unresolvedOwnerMessage: String =
        "Shipment document owner unresolved; routing items to the default (MySQL) database"
    override val unresolvedTokensLogKey: String = "shipmentDocumentTokens"

    fun <I> forEachShipmentDocumentOwnerBucket(
        items: List<I>,
        shipmentDocumentTokenOf: (I) -> Token<SHIPMENT_DOCUMENT>,
        block: (List<I>) -> Unit,
    ) {
        forEachOwnerBucket(items, shipmentDocumentTokenOf, shipmentDocumentRoutingKeyResolver::resolveOwnerTokens, block)
    }
}
