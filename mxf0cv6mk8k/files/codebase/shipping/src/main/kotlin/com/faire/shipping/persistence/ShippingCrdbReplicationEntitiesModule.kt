package com.faire.shipping.persistence

import com.faire.common.mapToSet
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

/**
 * Entities that map monolith-owned tables replicated into shipping's CockroachDB store.
 *
 * Kept out of [ShippingEntitiesModule] because that module is installed by `ShippingCommonModule`, which shipping's
 * MySQL-backed integration tests also install. Only one writable entity per table may be bound in an application, and
 * these entities carry `source_version` / token primary keys that the monolith's MySQL tables do not share — so tests
 * bind their MySQL-schema equivalents instead. This module is installed only from [ShippingCrdbReplicationModule].
 *
 * The CRDB version of every table in [ShippingReplicatedTable] is bound here. Tests bind the MySQL twin or this CRDB
 * entity from `TestShippingPersistenceModule` according to [com.faire.shipping.TestDb]; see [ShippingReplicatedTable]
 * for why the two must never meet.
 */
object ShippingCrdbReplicationEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = ShippingReplicatedTable.all.mapToSet { it.crdbEntity }
}
