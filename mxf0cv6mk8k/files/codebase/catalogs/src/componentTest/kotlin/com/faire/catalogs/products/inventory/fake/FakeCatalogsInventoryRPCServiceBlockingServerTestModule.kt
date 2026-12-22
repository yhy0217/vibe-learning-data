package com.faire.catalogs.products.inventory.fake

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.core.env.ConfigVars
import com.faire.core.env.FakeConfigVars
import com.faire.core.event.NoopEventConsumer.Companion.NoopConsumerModule
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.core.event.TestEventsModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.tracer.TestTracerModule

/**
 * Sets up a system-under-test (SUT) for testing the Fake implementations
 * of the catalogs inventory blocking server RPC endpoints.
 *
 * The SUT includes:
 * - ServiceEventFixture (used for test setup)
 * - TestEventBus (used for test validation)
 * - The fake implementations of the inventory endpoints.
 *
 * Downstream deps use the existing fakes and/or noop implementations to isolate the SUT to only the intended classes
 */
internal object FakeCatalogsInventoryRPCServiceBlockingServerTestModule : KAbstractModule() {
    override fun configure() {
        // Downstream dependencies
        install(TestTracerModule)

        // Inventory service client module
        install(FakeCatalogsInventoryServiceClientModule)
        bind<ConfigVars>().toInstance(FakeConfigVars())

        // ServiceEventFixture stuff
        install(TestEventsModule())
        install(TestClockModule())
        install(ServiceEventFixtureModule)

        install(InventoryQuantityAdaptersModule)

        // don't need a DB, we just need to verify emitted events.
        install(NoopConsumerModule<ProductEvent>())
        install(NoopConsumerModule<ProductOptionEvent>())
        install(NoopConsumerModule<AvailableInventoryChangeEvent>())
        bind<Transactor>().toInstance(FakeTransactor)
    }
}
