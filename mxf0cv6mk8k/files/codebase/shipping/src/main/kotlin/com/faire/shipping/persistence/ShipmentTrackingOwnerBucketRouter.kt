package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipments.backend_views.ShipmentTrackingIdentifiers
import com.faire.shipments.backend_views.ShipmentTrackingOwnerResolver
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * [OwnerBucketRouter] for Sapient tracking ingresses that hold only a Royal Mail tracking code and a
 * vendor shipment id: buckets each update by its brand/retailer owner resolved from those
 * identifiers. Must run before any DB access locks the scope's `DatabaseSelector`.
 */
@Singleton
class ShipmentTrackingOwnerBucketRouter @Inject internal constructor(
    private val shipmentTrackingOwnerResolver: ShipmentTrackingOwnerResolver,
) : OwnerBucketRouter<Token<*>>() {
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration
    override val unresolvedOwnerInvariantKey: String = "shipment-tracking-owner-unresolved"
    override val unresolvedOwnerMessage: String =
        "Shipment tracking owner unresolved; routing items to the default (MySQL) database"
    override val unresolvedTokensLogKey: String = "trackingIdentifiers"

    fun <I> forEachTrackingOwnerBucket(
        items: List<I>,
        identifiersOf: (I) -> ShipmentTrackingIdentifiers,
        block: (List<I>) -> Unit,
    ) {
        forEachOwnerBucketByKey(
            items,
            identifiersOf,
            shipmentTrackingOwnerResolver::resolveOwnerTokens,
            { "${it.trackingCode}/${it.vendorShipmentId}" },
            block,
        )
    }
}
