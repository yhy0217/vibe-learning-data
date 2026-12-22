package com.faire.client.fake

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductInformationEvent
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.catalogs.taxonomy.CatalogsDefaultTaxonomyTypeTestUtilModule
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.catalogs.test.LoopingConstructedProductLoader
import com.faire.catalogs.test.NoopTestProductImageCreator
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopCategoryTreeNodesModule
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopEventHandlersModule
import com.faire.catalogs.test.TestProductImageCreator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.FakeEnvModule
import com.faire.core.env.ServiceName
import com.faire.core.event.NoopEventConsumer.Companion.NoopConsumerModule
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.core.event.TestEventsModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.TestClockModule
import com.faire.images.ImageEvent
import com.faire.localization.LocaleKey
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.product.CustomMerchandisingTypeProductBuilder
import com.faire.product.CustomProductCreateData
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.TaxonomyTypeLocalizedDataEvent
import com.faire.taxonomy.TestTaxonomyFetcherModule
import com.faire.tracer.TestTracerModule
import io.mockk.every
import io.mockk.mockk

/**
 * Sets up a system-under-test (SUT) for testing the Fake implementations of the catalogs blocking server RPC endpoints.
 *
 * The SUT includes:
 * - ServiceEventFixture (used for test setup)
 * - TestEventBus (used for test validation)
 * - ReplicationBasedProductBuilder (required by some of the implementations)
 * - The fake implementations of the endpoints.
 *
 * Downstream deps use the existing fakes and/or noop implementations to isolate the SUT to only the intended classes
 */
internal object FakeCatalogsRPCServiceBlockingServerTestModule : KAbstractModule() {
    override fun configure() {
        // Random downstream dependencies
        install(FakeAudienceProfileLookupModule)
        install(FakeCatalogsServiceClientModule)
        install(CatalogsDefaultTaxonomyTypeTestUtilModule)
        install(TestTaxonomyFetcherModule)
        install(TestTracerModule)

        // ServiceEventFixture stuff
        install(TestEventsModule())
        install(TestClockModule())
        install(ServiceEventFixtureModule)
        install(TestSessionDataProviderModule())

        // Dependencies of ReplicationBasedProductBuilder
        bind<ReplicationBasedProductBuilder.ConstructedProductLoader>().to<LoopingConstructedProductLoader>()
        install(ReplicationBasedProductBuilderNoopCategoryTreeNodesModule)
        install(FakeEnvModule)
        install(DefaultSettingsModule())
        val stubBrandCatalogLocaleKeyProvider = mockk<BrandCatalogLocaleKeyProvider> {
            every { getDefaultLocaleKey(any<Token<BRAND>>()) } returns LocaleKey.ENGLISH
        }
        bind<BrandCatalogLocaleKeyProvider>().toInstance(stubBrandCatalogLocaleKeyProvider)

        val stubCustomMerchandisingTypeProductBuilder = mockk<CustomMerchandisingTypeProductBuilder> {
            every { this@mockk.build(any<CustomProductCreateData>()) } returns BrandProductUpdate()
        }
        bind<CustomMerchandisingTypeProductBuilder>().toInstance(stubCustomMerchandisingTypeProductBuilder)
        install(InventoryQuantityAdaptersModule)

        // don't need a DB, we just need to verify emitted events.
        install(ReplicationBasedProductBuilderNoopEventHandlersModule)
        install(NoopConsumerModule<ProductEvent>())
        install(NoopConsumerModule<ProductOptionEvent>())
        install(NoopConsumerModule<ProductVariationMapEvent>())
        install(NoopConsumerModule<ProductCollectionEvent>())
        install(NoopConsumerModule<TaxonomyTypeEvent>())
        install(NoopConsumerModule<TaxonomyTypeLocalizedDataEvent>())
        install(NoopConsumerModule<TaxonomyAttributeEvent>())
        install(NoopConsumerModule<TaxonomyAttributeValueEvent>())
        install(NoopConsumerModule<ProductTaxonomyAttributeValueEvent>())
        install(NoopConsumerModule<AvailableInventoryChangeEvent>())
        install(NoopConsumerModule<ImageEvent>())
        install(NoopConsumerModule<ProductLocalizedDataEvent>())
        install(NoopConsumerModule<ProductInformationEvent>())
        bind<TestProductImageCreator>().to<NoopTestProductImageCreator>()
        bind<Transactor>().toInstance(FakeTransactor)
        bind<ServiceName>().toInstance(ServiceName("test"))
    }
}
