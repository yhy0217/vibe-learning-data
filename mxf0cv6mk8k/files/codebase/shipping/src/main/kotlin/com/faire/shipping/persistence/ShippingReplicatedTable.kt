package com.faire.shipping.persistence

import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.shipments.DbShipWithFaireAvailabilityServicesOverrideBase
import com.faire.shipments.DbTrackedDataShippingRateBase
import com.faire.shipments.event_consumers.ShippingAddressBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingAutoReimbursementProfileBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingBrandBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingBrandMilestoneBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingBrandOrderBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingBrandShippingCarrierBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingInventoryLocationBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingRetailerBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingShipWithFaireAvailabilityServicesOverrideBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingTrackedDataShippingRateBatchReplicatedEntityEventConsumer
import com.faire.shipping.persistence.entities.DbShippingAddress
import com.faire.shipping.persistence.entities.DbShippingAddressBase
import com.faire.shipping.persistence.entities.DbShippingAutoReimbursementProfile
import com.faire.shipping.persistence.entities.DbShippingAutoReimbursementProfileBase
import com.faire.shipping.persistence.entities.DbShippingBrand
import com.faire.shipping.persistence.entities.DbShippingBrandBase
import com.faire.shipping.persistence.entities.DbShippingBrandMilestone
import com.faire.shipping.persistence.entities.DbShippingBrandMilestoneBase
import com.faire.shipping.persistence.entities.DbShippingBrandOrder
import com.faire.shipping.persistence.entities.DbShippingBrandOrderBase
import com.faire.shipping.persistence.entities.DbShippingBrandShippingCarrier
import com.faire.shipping.persistence.entities.DbShippingBrandShippingCarrierBase
import com.faire.shipping.persistence.entities.DbShippingInventoryLocation
import com.faire.shipping.persistence.entities.DbShippingRetailer
import com.faire.shipping.persistence.entities.DbShippingRetailerBase
import com.faire.shipping.persistence.entities.DbShippingShipWithFaireAvailabilityServicesOverride
import com.faire.shipping.persistence.entities.DbShippingTrackedDataShippingRate
import kotlin.reflect.KClass

/**
 * TLDR: This class is the registry of tables that are being replicated from the monolith to the shipping service,
 * where we will be switching the database reads from the monolith MySQL database towards the shipping replicated
 * version of the entity in CockroachDB. Adding a definition here provides validation that there is a defined MySQL
 * entity for tests, CRDB entity for replication, and a replication entity consumer for CRDB.
 *
 * Every replicated table is mapped by more than one entity class, because the two stores key the same columns
 * differently:
 *
 * - [BASE] is the `@MappedSuperclass` holding the columns that application logic reads and writes. It deliberately
 *   declares no key column, `version` or `source_version`: the key columns are mapped differently by each version of
 *   the entity, and `version` has to be declared on each concrete `@Entity` because
 *   `EntityClassMustHaveVersionOrBeImmutable` only inspects a class's own declarations.
 * - [crdbEntity] is shipping's copy, keyed on the columns the monolith identifies a row by — its token, or the
 *   natural key the replication event carries when the table has no token — with a `@Transient` `id` and a
 *   `source_version` column. It may additionally declare the [crdbOnlyColumns]: data the replication event carries
 *   that the monolith table itself does not store, so the MySQL twin cannot map it.
 * - A MySQL-schema version of the entity lives in `testFixtures`. It is writable, and exists so that tests can seed
 *   these tables while the shipping service still runs against the monolith's MySQL database; production never binds
 *   it. Queries that read a [crdbOnlyColumns] column only work against CockroachDB.
 *
 * The two versions may never be bound in the same application, because
 * [com.faire.persistence.entityset.MutableEntityTablesKey] rejects two mutable entities on one table.
 * Deriving [ShippingCrdbReplicationEntitiesModule] and `TestShippingPersistenceModule` from this single declaration is
 * what keeps the two entity sets from drifting into that failure. Tests may bind the MySQL twin or [crdbEntity]
 * depending on which database they are exercising, and must never bind both in the same SessionFactory.
 *
 * [consumer] is the table's replication consumer, installed by [ShippingCrdbReplicationModule] alongside the entity
 * binding it writes.
 */
sealed class ShippingReplicatedTable<BASE : DbEntity>(
    val tableName: String,
    val crdbEntity: KClass<out BASE>,
    val consumer: KClass<out BatchEventConsumer<*>>,
    val crdbOnlyColumns: Set<String> = setOf(),
) {
    data object Addresses : ShippingReplicatedTable<DbShippingAddressBase>(
        tableName = "addresses",
        crdbEntity = DbShippingAddress::class,
        consumer = ShippingAddressBatchReplicatedEntityEventConsumer::class,
        crdbOnlyColumns = setOf(DbShippingAddress::retailerToken.name),
    )

    data object Brands : ShippingReplicatedTable<DbShippingBrandBase>(
        tableName = "brands",
        crdbEntity = DbShippingBrand::class,
        consumer = ShippingBrandBatchReplicatedEntityEventConsumer::class,
    )

    data object BrandMilestones : ShippingReplicatedTable<DbShippingBrandMilestoneBase>(
        tableName = "brand_milestones",
        crdbEntity = DbShippingBrandMilestone::class,
        consumer = ShippingBrandMilestoneBatchReplicatedEntityEventConsumer::class,
    )

    data object BrandOrders : ShippingReplicatedTable<DbShippingBrandOrderBase>(
        tableName = "brand_orders",
        crdbEntity = DbShippingBrandOrder::class,
        consumer = ShippingBrandOrderBatchReplicatedEntityEventConsumer::class,
    )

    data object BrandShippingCarriers : ShippingReplicatedTable<DbShippingBrandShippingCarrierBase>(
        tableName = "brand_shipping_carriers",
        crdbEntity = DbShippingBrandShippingCarrier::class,
        consumer = ShippingBrandShippingCarrierBatchReplicatedEntityEventConsumer::class,
    )

    data object AutoReimbursementProfiles : ShippingReplicatedTable<DbShippingAutoReimbursementProfileBase>(
        tableName = "auto_reimbursement_profiles",
        crdbEntity = DbShippingAutoReimbursementProfile::class,
        consumer = ShippingAutoReimbursementProfileBatchReplicatedEntityEventConsumer::class,
    )

    data object InventoryLocations : ShippingReplicatedTable<DbTimestampedEntity>(
        tableName = "inventory_locations",
        crdbEntity = DbShippingInventoryLocation::class,
        consumer = ShippingInventoryLocationBatchReplicatedEntityEventConsumer::class,
    )

    data object Retailers : ShippingReplicatedTable<DbShippingRetailerBase>(
        tableName = "retailers",
        crdbEntity = DbShippingRetailer::class,
        consumer = ShippingRetailerBatchReplicatedEntityEventConsumer::class,
    )

    data object TrackedDataShippingRates : ShippingReplicatedTable<DbTrackedDataShippingRateBase>(
        tableName = "tracked_data_shipping_rates",
        crdbEntity = DbShippingTrackedDataShippingRate::class,
        consumer = ShippingTrackedDataShippingRateBatchReplicatedEntityEventConsumer::class,
    )

    data object ShipWithFaireAvailableServicesOverrides :
        ShippingReplicatedTable<DbShipWithFaireAvailabilityServicesOverrideBase>(
            tableName = "ship_with_faire_available_services_overrides",
            crdbEntity = DbShippingShipWithFaireAvailabilityServicesOverride::class,
            consumer = ShippingShipWithFaireAvailabilityServicesOverrideBatchReplicatedEntityEventConsumer::class,
        )

    companion object {
        /**
         * Lazy because an eager initializer would run inside this class's `<clinit>`, which a nested object's own
         * construction forces first: touching a table before [all] would read its `INSTANCE` field while it is still
         * null.
         */
        val all: Set<ShippingReplicatedTable<*>> by lazy {
            ShippingReplicatedTable::class.sealedSubclasses.mapToSet {
                checkNotNull(it.objectInstance) {
                    "$it must be an object so that every replicated table can be enumerated"
                }
            }
        }
    }
}
