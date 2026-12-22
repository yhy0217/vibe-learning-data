package com.faire.shipping.persistence

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.MigratingEntityRouter
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipments.backend_views.ShipmentByEasyPostIdRoutingKeyResolver
import com.faire.shipments.backend_views.ShipmentByEasyPostTrackerIdRoutingKeyResolver
import com.faire.shipments.backend_views.ShipmentRoutingKeyResolver
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UNRESOLVED_OWNER_ROUTING_TOKEN
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * [OwnerBucketRouter] for `Token<SHIPMENT>` ingresses, routing by each shipment's brand/retailer
 * owner. Also offers single-scope [routeByShipmentOwner]/[routeByShipmentOwners] helpers. Must run
 * before any DB access locks the scope's `DatabaseSelector`.
 */
@Singleton
internal class ShipmentOwnerRouter @Inject constructor(
    private val migratingEntityRouter: MigratingEntityRouter,
    private val shipmentRoutingKeyResolver: ShipmentRoutingKeyResolver,
    private val shipmentByEasyPostIdRoutingKeyResolver: ShipmentByEasyPostIdRoutingKeyResolver,
    private val shipmentByEasyPostTrackerIdRoutingKeyResolver: ShipmentByEasyPostTrackerIdRoutingKeyResolver,
) : OwnerBucketRouter<Token<*>>() {
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration
    override val unresolvedOwnerInvariantKey: String = "shipment-owner-unresolved"
    override val unresolvedOwnerMessage: String =
        "Shipment owner unresolved; routing items to the default (MySQL) database"
    override val unresolvedTokensLogKey: String = "shipmentTokens"

    fun routeByShipmentOwner(shipmentToken: Token<SHIPMENT>) {
        routeByShipmentOwners(listOf(shipmentToken))
    }

    /** Bad-requests if [shipmentTokens] span multiple routing keys. */
    fun routeByShipmentOwners(shipmentTokens: List<Token<SHIPMENT>>) {
        if (shipmentTokens.isEmpty()) return
        migratingEntityRouter.route(migrationConfiguration, resolveSingleOwner(shipmentTokens))
    }

    fun <R> withShipmentOwnersRouting(shipmentTokens: List<Token<SHIPMENT>>, block: () -> R): R {
        if (shipmentTokens.isEmpty()) return block()
        return migratingEntityRouter.withDatabaseRouting(
            config = migrationConfiguration,
            identifier = resolveSingleOwner(shipmentTokens),
            block = block,
        )
    }

    fun routeByBrandOwner(brandOwnerToken: Token<BRAND>?) {
        migratingEntityRouter.route(migrationConfiguration, brandOwnerToken ?: UNRESOLVED_OWNER_ROUTING_TOKEN)
    }

    fun routeByEasyPostShipmentOwner(easyPostShipmentId: String) {
        val owner = shipmentByEasyPostIdRoutingKeyResolver
            .resolveOwnerTokensByEasyPostShipmentIds(listOf(easyPostShipmentId))
            .getValue(easyPostShipmentId)
        migratingEntityRouter.route(migrationConfiguration, owner)
    }

    fun <I> forEachShipmentOwnerBucket(
        items: List<I>,
        shipmentTokenOf: (I) -> Token<SHIPMENT>,
        block: (List<I>) -> Unit,
    ) {
        forEachOwnerBucket(items, shipmentTokenOf, shipmentRoutingKeyResolver::resolveOwnerTokens, block)
    }

    /** Like [forEachShipmentOwnerBucket], but collects each per-database block's result. */
    fun <I, R> mapEachShipmentOwnerBucket(
        items: List<I>,
        shipmentTokenOf: (I) -> Token<SHIPMENT>,
        block: (List<I>) -> R,
    ): List<R> =
        mapEachOwnerBucket(items, shipmentTokenOf, shipmentRoutingKeyResolver::resolveOwnerTokens, block)

    /**
     * Like [forEachShipmentOwnerBucket], but keyed by EasyPost shipment id — resolves each id's
     * routing key and runs [block] once per database those keys resolve to, each in its own routed
     * sub-scope. Use for batches (jobs, tasks) that hold only `easyPostShipmentId`s and span multiple
     * owners.
     */
    fun forEachEasyPostShipmentOwnerBucket(
        easyPostShipmentIds: List<String>,
        block: (List<String>) -> Unit,
    ) {
        forEachOwnerBucketByKey(
            easyPostShipmentIds,
            { it },
            shipmentByEasyPostIdRoutingKeyResolver::resolveOwnerTokensByEasyPostShipmentIds,
            { it },
            block,
        )
    }

    /**
     * Resolves every routing key a single EasyPost tracker id belongs to and runs [block] once per
     * distinct database those keys resolve to, collecting each invocation's result.
     */
    fun <R> forEachEasyPostTrackerOwner(easyPostTrackerId: String, block: () -> R): List<R> {
        val routingKeys = shipmentByEasyPostTrackerIdRoutingKeyResolver
            .resolveOwnerTokensByEasyPostTrackerIds(listOf(easyPostTrackerId))
            .getValue(easyPostTrackerId)
        return bucketedMigratingEntityRouter.mapEachRoutedBucket(
            config = migrationConfiguration,
            items = routingKeys.toList(),
            routingKeyOf = { it },
        ) { block() }
    }

    private fun resolveSingleOwner(shipmentTokens: List<Token<SHIPMENT>>): Token<*> {
        val owners = shipmentRoutingKeyResolver.resolveOwnerTokens(shipmentTokens).values.toSet()
        requireRequest(owners.size <= 1) {
            "Shipments must belong to a single owner to route, found ${owners.size}"
        }
        return owners.single()
    }
}
