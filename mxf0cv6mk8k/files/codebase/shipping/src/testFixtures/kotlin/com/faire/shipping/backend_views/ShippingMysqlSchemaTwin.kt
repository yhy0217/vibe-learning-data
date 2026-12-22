package com.faire.shipping.backend_views

import com.faire.core.event.BatchEventConsumer
import com.faire.persistence.DbEntity
import com.faire.shipping.TestDb
import com.faire.shipping.persistence.ShippingReplicatedTable
import com.faire.shipping.persistence.ShippingReplicatedTable.Addresses
import com.faire.shipping.persistence.ShippingReplicatedTable.AutoReimbursementProfiles
import com.faire.shipping.persistence.ShippingReplicatedTable.BrandMilestones
import com.faire.shipping.persistence.ShippingReplicatedTable.BrandOrders
import com.faire.shipping.persistence.ShippingReplicatedTable.BrandShippingCarriers
import com.faire.shipping.persistence.ShippingReplicatedTable.Brands
import com.faire.shipping.persistence.ShippingReplicatedTable.InventoryLocations
import com.faire.shipping.persistence.ShippingReplicatedTable.Retailers
import com.faire.shipping.persistence.ShippingReplicatedTable.ShipWithFaireAvailableServicesOverrides
import com.faire.shipping.persistence.ShippingReplicatedTable.TrackedDataShippingRates
import kotlin.reflect.KClass

/**
 * The MySQL-schema version of this replicated table: the entity shipping's MySQL-backed tests bind in place of the
 * CockroachDB entity that production binds.
 */
fun ShippingReplicatedTable<*>.mysqlSchemaTwin(): KClass<out DbEntity> = when (this) {
    is Addresses -> sharingBase(DbTestShippingAddress::class)
    is Brands -> sharingBase(DbTestShippingBrand::class)
    is BrandMilestones -> sharingBase(DbTestShippingBrandMilestone::class)
    is BrandOrders -> sharingBase(DbTestShippingBrandOrder::class)
    is BrandShippingCarriers -> sharingBase(DbTestShippingBrandShippingCarrier::class)
    is InventoryLocations -> sharingBase(DbTestShippingInventoryLocation::class)
    is AutoReimbursementProfiles -> sharingBase(DbTestShippingAutoReimbursementProfile::class)
    is Retailers -> sharingBase(DbTestShippingRetailer::class)
    is TrackedDataShippingRates -> sharingBase(DbTestShippingTrackedDataShippingRate::class)
    is ShipWithFaireAvailableServicesOverrides ->
        sharingBase(DbTestShippingShipWithFaireAvailabilityServicesOverride::class)
}

fun ShippingReplicatedTable<*>.entityFor(db: TestDb): KClass<out DbEntity> = when (db) {
    TestDb.MYSQL -> mysqlSchemaTwin()
    TestDb.CRDB -> crdbEntity
}

fun ShippingReplicatedTable<*>.replicationConsumerFor(db: TestDb): KClass<out BatchEventConsumer<*>> = when (db) {
    TestDb.MYSQL -> mysqlTestConsumer()
    TestDb.CRDB -> consumer
}

private fun ShippingReplicatedTable<*>.mysqlTestConsumer(): KClass<out BatchEventConsumer<*>> = when (this) {
    is Addresses -> ShippingAddressMysqlTestReplicationEventConsumer::class
    is AutoReimbursementProfiles -> ShippingAutoReimbursementProfileMysqlTestReplicationEventConsumer::class
    is BrandMilestones -> ShippingBrandMilestoneMysqlTestReplicationEventConsumer::class
    is BrandShippingCarriers -> ShippingBrandShippingCarrierMysqlTestReplicationEventConsumer::class
    is Brands -> ShippingBrandMysqlTestReplicationEventConsumer::class
    is InventoryLocations -> ShippingInventoryLocationMysqlTestReplicationEventConsumer::class
    is Retailers -> ShippingRetailerMysqlTestReplicationEventConsumer::class
    is TrackedDataShippingRates -> ShippingTrackedDataShippingRateMysqlTestReplicationEventConsumer::class
    is BrandOrders -> ShippingBrandOrderMysqlTestReplicationEventConsumer::class
    is ShipWithFaireAvailableServicesOverrides ->
        ShippingShipWithFaireAvailabilityServicesOverrideMysqlTestReplicationEventConsumer::class
}

/**
 * Provides type validation against a common base class for the MySQL and CRDB versions of a table view.
 */
private fun <BASE : DbEntity> ShippingReplicatedTable<BASE>.sharingBase(
    entity: KClass<out BASE>,
): KClass<out DbEntity> = entity
