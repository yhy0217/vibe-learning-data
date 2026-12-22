package com.faire.shipping

import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.inject.typeLiteral
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.shipping.backend_views.entityFor
import com.faire.shipping.backend_views.replicationConsumerFor
import com.faire.shipping.persistence.ShippingReplicatedTable
import com.faire.shipping.pickups.DbTestPickupSupportedPostalCode
import kotlin.reflect.KClass

/**
 * Hibernate entity set for [TestShippingAppModule], chosen from [db]. Shipping itests run against both MySQL
 * (default) and CRDB (`FAIRE_TEST_DB=CRDB`) so the same fixtures can exercise either store.
 *
 * Replicated tables have two writable mappings of the same SQL table: a MySQL-schema twin in testFixtures and the
 * production CRDB entity. Only one may be bound in a SessionFactory; see [ShippingReplicatedTable].
 *
 * MySQL tests still share the monolith database, so they bind the twin (and the MySQL test consumer when rows are
 * event-seeded). CRDB tests bind [ShippingReplicatedTable.crdbEntity] and the production consumer.
 *
 * The explicit list of entities below covers fixtures the registry does not describe, plus the MySQL twin of any
 * registry table this module keeps bound in both modes; the registry loop skips those tables so that two mappings of
 * one SQL table never meet, and production replication still binds their CRDB entities through
 * [com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule]. A fixture that reaches another entity
 * through a MySQL foreign key has no CRDB counterpart column, so tests seeding it run only in MySQL mode.
 */
internal class TestShippingPersistenceModule(
    private val db: TestDb,
) : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> =
        ShippingReplicatedTable.all.mapToSet { it.entityFor(db) } + DbTestPickupSupportedPostalCode::class

    override fun configureOther() {
        for (table in ShippingReplicatedTable.all) {
            install(
                BatchEventConsumerModule.create(
                    consumerTypeLiteral = table.replicationConsumerFor(db).typeLiteral(),
                ),
            )
        }
    }
}
