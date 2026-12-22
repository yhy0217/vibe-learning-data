package com.faire.carts

import com.faire.FakeInalyticsServiceClientModule
import com.faire.capabilities.FakeCapabilitiesS2sClientModule
import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.CartsAppModule.Companion.CART_FETCHER_PRODUCER_GRAPH_EXECUTOR_NAME
import com.faire.carts.CartsAppModule.Companion.CART_ITEM_AVAILABILITY_GRAPH_EXECUTOR_NAME
import com.faire.carts.CartsAppModule.Companion.CART_UPDATE_PRODUCER_GRAPH_EXECUTOR_NAME
import com.faire.carts.availability.CartItemAvailabilityExecutor
import com.faire.carts.issues.auto_resolution.CartItemIssueAutoResolutionModule
import com.faire.carts.issues.auto_resolution.CartItemIssueResolverModule
import com.faire.carts.issues.auto_resolution.TestCartItemIssueResolverModule
import com.faire.carts.producers.CartFetcherExecutor
import com.faire.carts.producers.CartUpdateExecutor
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.taxonomy.CatalogsDefaultTaxonomyTypeTestUtilModule
import com.faire.common.RedactedString
import com.faire.common.test.ForTests
import com.faire.core.env.ContainerType
import com.faire.core.executors.FaireExecutors
import com.faire.core.http.OkHttpClientModule
import com.faire.core.inject.newMultibinder
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.SeedMapFilter
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.machine_learning.TestBackendMachineLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.AuthenticationTokenProvider
import com.faire.core.session.HmacSessionCookieCodec
import com.faire.core.session.SessionCookieCodec
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.session.jwt.TestSessionsJwtModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.entities.FakeInternalEntityClientModule
import com.faire.events.EventRecordKinesisRecorderModule
import com.faire.events.TestEventRecorderModule
import com.faire.images.FakeInternalImageClientModule
import com.faire.inference.features.FakeInferenceFeatureStoreClientModule
import com.faire.misk.authentication.UserSessionAuthorizationInterceptorTestModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.timeturner.MiskTimeTurnerModule
import com.faire.money.CartsConversionRateRetrieverModule
import com.faire.orders.FakeInternalCustomProductBrandOrderModule
import com.faire.orders.TestInternalOrderCalculatorServiceModule
import com.faire.persistence.TestCockroachDbModuleFactory
import com.faire.producers.migrations.TestProducerMigrationModule
import com.faire.retailers.client.FakeRetailersServiceClientModule
import com.faire.retailers.free_shipping.FakeInsiderFreeShippingCheckerServiceApi
import com.faire.retailers.free_shipping.InsiderFreeShippingCheckerServiceApi
import com.faire.sessions.FakeSessionsClientModule
import com.faire.shipments.client.FakeShipToAddressClientModule
import com.faire.taxonomy.TestTaxonomyFetcherModule
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.inject.ReusableTestModule
import misk.web.NetworkInterceptor
import org.junit.jupiter.api.extension.BeforeEachCallback
import wisp.deployment.TESTING
import java.util.concurrent.ExecutorService

private val config = MiskConfig.load<CartsAppConfig>(CARTS_APP_NAME, TESTING)

internal class TestCartsAppModule(
    private val useFakeConversionRateRetriever: Boolean = true,
    private val bindRealCartItemIssueResolvers: Boolean = true,
    private val bindUserSessionAuthorizationInterceptor: Boolean = false,
) : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(CartsAppCommonModule(config)).with(
                TestCartsAppOverridesModule(
                    useFakeConversionRateRetriever = useFakeConversionRateRetriever,
                    bindRealCartItemIssueResolvers = bindRealCartItemIssueResolvers,
                    bindUserSessionAuthorizationInterceptor = bindUserSessionAuthorizationInterceptor,
                ),
            ),
        )
    }
}

private class TestCartsAppOverridesModule(
    private val useFakeConversionRateRetriever: Boolean,
    private val bindRealCartItemIssueResolvers: Boolean,
    private val bindUserSessionAuthorizationInterceptor: Boolean,
) : KAbstractModule() {
    override fun configure() {
        install(ConfigModule.create(CARTS_APP_NAME, config))

        install(
            BaseFaireMiskTestModule(
                serviceName = CARTS_APP_NAME,
                webConfig = config.web,
                installJobPublisher = true,
                installSettings = true,
                installExecutorJobPublisher = true,
                installNoopStringTranslator = false,
                testSessionDataProviderType = TestSessionDataProviderType.ACTION_SCOPE,
            ),
        )

        bindSet<SeedMapFilter> {}

        binder().newMultibinder<NetworkInterceptor.Factory>(ForTests::class.java)

        install(FakeInalyticsServiceClientModule)

        install(MiskTimeTurnerModule)
        install(TestAmazonS3Module)
        install(NoopTicketedJobsModule)
        install(FakeRetailersServiceClientModule)
        install(
            object : KAbstractModule() {
                override fun configure() {
                    bind<AuthenticationTokenProvider>().toInstance(object : AuthenticationTokenProvider {
                        override fun get(): RedactedString? {
                            return RedactedString("fake")
                        }

                        override fun getOrThrow(): RedactedString {
                            return get() ?: throw IllegalStateException("No token found")
                        }
                    })
                }
            },
        )
        install(OkHttpClientModule)
        install(FakeInternalEntityClientModule)
        install(FakeInternalImageClientModule)
        install(FakeShipToAddressClientModule)

        bind<InsiderFreeShippingCheckerServiceApi>().to<FakeInsiderFreeShippingCheckerServiceApi>()
        install(TestEventRecorderModule)
        install(TestStringTranslatorModule)

        install(EventRecordKinesisRecorderModule)

        install(FakeSessionsClientModule())
        install(TestSessionsJwtModule())
        install(FakeCapabilitiesS2sClientModule)
        install(TestSessionDataProviderModule())
        bind<SessionCookieCodec>().to<HmacSessionCookieCodec>()

        install(TestCockroachDbModuleFactory.create(CARTS_APP_NAME))
        install(CartsSchemaValidatorSuppressionsModule)

        if (useFakeConversionRateRetriever) {
            install(TestCartsConversionRateRetrieverModule)
        } else {
            install(CartsConversionRateRetrieverModule)
            install(
                object : KAbstractModule() {
                    override fun configure() {
                        multibind<BeforeEachCallback>().to<CartsTestConversionRateSeeder>()
                    }
                },
            )
        }

        if (bindRealCartItemIssueResolvers) {
            install(CartItemIssueResolverModule)
        } else {
            install(TestCartItemIssueResolverModule)
        }
        install(CartItemIssueAutoResolutionModule(containerType = ContainerType.DEVELOPMENT))

        if (bindUserSessionAuthorizationInterceptor) {
            install(UserSessionAuthorizationInterceptorTestModule())
        }

        install(TestCartsEventsModule)
        install(TestCartsProductBuilderModule)
        install(TestCartsLocalizationModule)
        install(FakeCatalogsServiceClientModule)
        install(CatalogsDefaultTaxonomyTypeTestUtilModule)
        install(TestTaxonomyFetcherModule)
        install(FakeInternalCustomProductBrandOrderModule)
        install(FakeInferenceFeatureStoreClientModule)
        install(TestBackendMachineLearningModule(useRealGradientBoostingModel = false))
        install(TestProducerMigrationModule)
        install(TestInternalCartSummaryServiceModule)
        install(TestInternalOrderCalculatorServiceModule)
        install(FakeShipToAddressClientModule)
    }

    @Provides
    @Singleton
    @CartFetcherExecutor
    fun provideCartFetcherExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newDirectExecutorService(CART_FETCHER_PRODUCER_GRAPH_EXECUTOR_NAME)
    }

    @Provides
    @Singleton
    @CartUpdateExecutor
    fun provideCartUpdateExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newDirectExecutorService(CART_UPDATE_PRODUCER_GRAPH_EXECUTOR_NAME)
    }

    @Provides
    @Singleton
    @CartItemAvailabilityExecutor
    fun provideCartItemAvailabilityExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newDirectExecutorService(CART_ITEM_AVAILABILITY_GRAPH_EXECUTOR_NAME)
    }
}
