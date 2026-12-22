package com.faire.shipping.backend_views

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.TestEventsModule
import com.faire.core.inject.typeLiteral
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.TestDb
import com.faire.shipping.persistence.ShippingReplicatedTable

/** Seeds brands through the MySQL test replication consumer, for tests on the MySQL `brands` twin. */
object TestShippingBrandEventSeedModule : TestShippingBrandEventSeedModuleBase(TestDb.MYSQL)

/** Seeds brands through the production replication consumer, for tests on the CockroachDB `brands` replica. */
object TestShippingBrandCrdbEventSeedModule : TestShippingBrandEventSeedModuleBase(TestDb.CRDB)

abstract class TestShippingBrandEventSeedModuleBase(private val db: TestDb) : KAbstractModule() {
    override fun configure() {
        install(TestEventsModule())
        install(
            BatchEventConsumerModule.create(
                consumerTypeLiteral = ShippingReplicatedTable.Brands.replicationConsumerFor(db).typeLiteral(),
            ),
        )
    }
}
