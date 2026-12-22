package com.faire.layout

import com.faire.brands.referrals.client.FakeReferralCandidateServingClientModule
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.carts.CartClient
import com.faire.carts.FakeCartClient
import com.faire.catalogs.products.inventory.InventoryServiceEventNoopModule
import com.faire.cdn.TestCdnBackendModule
import com.faire.common.test.ForTests
import com.faire.conductor.FakeInternalConductorClientModule
import com.faire.core.cache.ForWireCache
import com.faire.core.cache.ForWireCacheDynamo
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.env.AwsRegion
import com.faire.core.env.FakeAwsRegions
import com.faire.core.executors.FaireExecutors
import com.faire.core.experimental.DeepLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.events.EventRecordKinesisRecorderModule
import com.faire.events.ImpressionsRecorderModule
import com.faire.events.TestEventRecorderModule
import com.faire.events.TestImpressionTesterModule
import com.faire.events.response_filters.TestImpressionsRecorderWireFiltersModule
import com.faire.images.TestCoreImageCdnHostProviderModule
import com.faire.images.TestCoreImageCdnUploaderModule
import com.faire.inference.pipeline.FakeInferencePipelineClientModule
import com.faire.insider.FakeInternalRetailerInsiderMembershipStateClientModule
import com.faire.layout.migrating.LayoutServiceConstants.LAYOUT_APP_NAME
import com.faire.layout.money.LayoutConversionRateRetrieverModule
import com.faire.layout.money.LayoutTestConversionRateSeeder
import com.faire.layout.money.TestLayoutConversionRateRetrieverModule
import com.faire.messenger.client.TestMessengerServiceClientModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.validation.ValidationModule
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.orders.FakeInternalRecentShipmentUpdatesClientModule
import com.faire.owned_tokens.OwnedTokenModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.retailers.client.FakeRetailersServiceClientModule
import com.faire.retailers.free_shipping.TestReplicatedInsiderFreeShippingCheckerModule
import com.faire.scenario.TestScenarioModule
import com.faire.search.FakeSearchServiceClientModule
import com.faire.search.funnel.metrics.ActionScopedSearchRequestMetadataModule
import com.faire.search.funnel.metrics.TestFunnelMetricModule
import com.faire.search.settings.ProductTileGridSettingsTestModule
import com.faire.seo.producers.FilterSectionsTitleExecutor
import com.faire.seo.producers.FilteredProductGridsExecutor
import com.faire.translations.OnDemandTranslatorModule
import com.faire.universal_terms.FakeInternalUniversalTermsFirstOrderEligibilityClientModule
import com.faire.vendor.amazon.FakeAmazonTranslateModule
import com.faire.vendor.portkey.FakePortkeyModule
import com.google.inject.Provides
import com.google.inject.multibindings.Multibinder
import com.google.inject.name.Names
import com.google.inject.util.Modules
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.inject.ReusableTestModule
import misk.web.NetworkInterceptor
import org.junit.jupiter.api.extension.BeforeEachCallback
import wisp.deployment.TESTING
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService

private val config = MiskConfig.load<LayoutAppConfig>(LAYOUT_APP_NAME, TESTING)

class TestLayoutAppModule(
    private val testSessionDataProviderType: TestSessionDataProviderType = TestSessionDataProviderType.ACTION_SCOPE,
) : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(LayoutAppCommonModule(config = config))
                .with(
                    TestLayoutOverridesModule(
                        useFakeConversionRateRetriever = true,
                        testSessionDataProviderType = testSessionDataProviderType,
                    ),
                ),
        )
    }
}

/**
 * Variant of [TestLayoutAppModule] that uses the real conversion rate retriever instead of a fake.
 * Use this only when testing conversion rate loading behaviour directly.
 */
class TestLayoutAppWithRealConversionRateModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(LayoutAppCommonModule(config = config))
                .with(TestLayoutOverridesModule(useFakeConversionRateRetriever = false)),
        )
    }
}

/**
 * Variant of [TestLayoutAppModule] that configures the injector as if the service is running in
 * the EU Central (eu-central-1) region with us-east-1 as the primary region.
 *
 * Use this instead of wrapping [TestLayoutAppModule] with [Modules.override] when a test requires
 * non-primary-region behaviour.
 */
class TestLayoutAppModuleEuCentralRegion : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestLayoutAppModule())
                .with(AwsRegionOverrideModule(region = "eu-central-1", primaryRegion = "us-east-1")),
        )
    }
}

/**
 * Variant of [TestLayoutAppModule] that configures the injector as if the service is running in
 * the EU West (eu-west-1) region with us-east-1 as the primary region.
 *
 * Use this instead of wrapping [TestLayoutAppModule] with [Modules.override] when a test requires
 * non-primary-region behaviour.
 */
class TestLayoutAppModuleEuWestRegion : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestLayoutAppModule())
                .with(AwsRegionOverrideModule(region = "eu-west-1", primaryRegion = "us-east-1")),
        )
    }
}

/**
 * Variant of [TestLayoutAppModule] that configures the injector as if the service is running in
 * the primary US East (us-east-1) region.
 *
 * Use this instead of wrapping [TestLayoutAppModule] with [Modules.override] when a test needs to
 * assert primary-region-only behaviour explicitly.
 */
class TestLayoutAppModulePrimaryRegion : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestLayoutAppModule())
                .with(AwsRegionOverrideModule(region = "us-east-1", primaryRegion = "us-east-1")),
        )
    }
}

private class AwsRegionOverrideModule(
    private val region: String,
    private val primaryRegion: String,
) : KAbstractModule() {
    override fun configure() {}

    @Provides
    @Singleton
    fun provideAwsRegion(): AwsRegion = FakeAwsRegions.create(
        region = region,
        primaryRegion = primaryRegion,
    )
}

private class TestLayoutOverridesModule(
    private val useFakeConversionRateRetriever: Boolean,
    private val testSessionDataProviderType: TestSessionDataProviderType = TestSessionDataProviderType.ACTION_SCOPE,
) : KAbstractModule() {
    override fun configure() {
        install(ConfigModule.create(LAYOUT_APP_NAME, config))

        install(
            BaseFaireMiskTestModule(
                serviceName = LAYOUT_APP_NAME,
                webConfig = config.web,
                installSettings = true,
                installJobPublisher = true,
                installNoopStringTranslator = false,
                testSessionDataProviderType = testSessionDataProviderType,
            ),
        )
        install(FakeRetailersServiceClientModule)
        bind<CartClient>().to<FakeCartClient>()
        install(TestAmazonS3Module)
        install(TestMessengerServiceClientModule)
        install(EventRecordKinesisRecorderModule)
        install(TestCockroachDbModule(LAYOUT_APP_NAME))
        install(FakeSearchServiceClientModule)
        install(TestReplicatedInsiderFreeShippingCheckerModule)
        install(TestEventRecorderModule)
        install(TestSharedLayoutExecutorServiceModule)
        install(TestCoreWireCacheModule)
        install(TestCapabilitiesModule)
        install(TestImpressionsRecorderWireFiltersModule)
        install(InventoryServiceEventNoopModule)
        install(FakeOkHttpClientModule)
        install(DeepLearningModule(useRealCalculator = false))
        install(TestLayoutRankingModule)
        install(TestLayoutLocalizationModule)

        if (useFakeConversionRateRetriever) {
            install(TestLayoutConversionRateRetrieverModule)
        } else {
            install(LayoutConversionRateRetrieverModule)
        }

        install(
            object : KAbstractModule() {
                override fun configure() {
                    if (!useFakeConversionRateRetriever) {
                        multibind<BeforeEachCallback>().to<LayoutTestConversionRateSeeder>()
                    }

                    multibind<BeforeEachCallback>().to<LayoutRecommenderDataTableSeeder>()
                    multibind<BeforeEachCallback>().to<BrandPageInfiniteScrollIntegrationTestDefaults>()
                }
            },
        )

        // [TestScenarioModule] is installed by default so any test can inject
        // [com.faire.scenario.TestScenarioRunner] and opt into a [com.faire.scenario.TestScenario]
        // (e.g. [com.faire.layout.categories.CategoriesTestScenario]) without overriding the test module.
        install(TestScenarioModule)

        // Register [TestSetupHelper] as a StatefulFake so [com.faire.scenario.TestScenarioRunner]
        // snapshots and restores its state.
        install(TestSetupHelperStatefulFakeModule)

        install(FakeInferencePipelineClientModule)
        install(ImpressionsRecorderModule(bindDefaultImpressionFilters = false))
        install(TestImpressionTesterModule)
        install(TestFunnelMetricModule)
        install(ActionScopedSearchRequestMetadataModule)
        install(ProductTileGridSettingsTestModule)
        install(TestCdnBackendModule())
        install(TestCoreImageCdnHostProviderModule)
        install(TestCoreImageCdnUploaderModule)
        install(FakeAmazonTranslateModule)
        install(OnDemandTranslatorModule)
        install(FakePortkeyModule)
        install(OwnedTokenModule)
        install(ValidationModule())
        install(FakeInternalConductorClientModule)
        install(FakeInternalRetailerInsiderMembershipStateClientModule)
        install(FakeInternalRecentShipmentUpdatesClientModule)
        install(FakeInternalUniversalTermsFirstOrderEligibilityClientModule)
        install(FakeReferralCandidateServingClientModule)
        Multibinder.newSetBinder(binder(), NetworkInterceptor.Factory::class.java, ForTests::class.java)

        install(LayoutIndexSuppressionsTestModule)

        // Override token count limits with test-friendly values (matches TestBackendLayoutModule)
        bind<Int>().annotatedWith(Names.named("maxNumberOfTokensInCarousel")).toInstance(6)
        bind<Int>().annotatedWith(Names.named("maxNumberOfTokensInSeeMorePage")).toInstance(7)
        bind<Int>().annotatedWith(Names.named("minNumberOfTokensInSeeMorePage")).toInstance(5)
    }

    @Singleton
    @Provides
    @FilterSectionsTitleExecutor
    fun provideFilterSectionsTitleExecutorService(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        val executorName = "filter-sections-title-graph-executor"
        return faireExecutors.newDirectExecutorService(executorName)
    }

    @Singleton
    @Provides
    @FilteredProductGridsExecutor
    fun provideFilteredProductExecutorService(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newDirectExecutorService("filtered-product-grids-graph-executor")
    }

    @Singleton
    @Provides
    @ForWireCache
    fun provideTestWireCacheRedisExecutor(): Executor {
        return Executor { runnable -> runnable.run() }
    }

    @Singleton
    @Provides
    @ForWireCacheDynamo
    fun provideTestWireCacheDynamoExecutor(): Executor {
        return Executor { runnable -> runnable.run() }
    }
}
