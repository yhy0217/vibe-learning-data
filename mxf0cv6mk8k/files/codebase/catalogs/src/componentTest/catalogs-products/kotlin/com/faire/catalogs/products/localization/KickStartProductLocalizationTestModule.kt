package com.faire.catalogs.products.localization

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brand.catalog.client.FakeInternalBrandCatalogFlagClientModule
import com.faire.brands.BrandEvent
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.catalog_verification.client.FakeInternalCatalogVerificationCheckClientModule
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsCommonModule
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.bulk_products.TestCatalogsBulkProductsClientsModule
import com.faire.catalogs.localization.TestCatalogsLocalizationModule
import com.faire.catalogs.money.TestCatalogsConversionRateRetrieverModule
import com.faire.catalogs.pricing_parity.brand_penalty.FakeBrandPenaltyRPCServiceClientModule
import com.faire.catalogs.products.TestCatalogsDbSearchModule
import com.faire.catalogs.products.TestCatalogsProductsModule
import com.faire.catalogs.products.TestProductsWireCacheModule
import com.faire.catalogs.taxonomy.CatalogsDefaultTaxonomyTypeTestUtilModule
import com.faire.catalogs.test.CatalogsProductBuilderModule
import com.faire.catalogs.translations.CatalogsTranslationClientModule
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.env.ContainerType
import com.faire.core.jobqueue.SeedMapFilter
import com.faire.core.localization.persistence.TestLocalizationDynamoModule
import com.faire.core.machine_learning.TestBackendMachineLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.employees.ReplicatedEmployeesModule
import com.faire.core.session.jwt.TestSessionsJwtModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.email.OutgoingEmailSender
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.email.client.InternalOutgoingEmailServiceApi
import com.faire.email.client.OutgoingEmailClient
import com.faire.events.TestEventRecorderModule
import com.faire.image_crop.FakeInternalImageCropClientModule
import com.faire.images.FakeInternalImageClientModule
import com.faire.internal_service.TestRpcAdminCommentCreatorModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.sessions.FakeSessionsClientModule
import com.faire.shop_integration.client.TestShopIntegrationClientModule
import com.faire.slack.FakeSlackModule
import com.faire.tasks.TaskRunnerModule
import com.faire.tasks.TasksModule
import com.faire.tax.FakeInternalProductTaxProfilesClientModule
import com.faire.taxonomy.TestTaxonomyFetcherModule
import com.faire.translations.GptTranslationHandler
import com.faire.translations.StubGptTranslationHandler
import com.faire.translator.client.FakeTranslatorClient
import com.faire.translator.client.FakeTranslatorClientModule
import com.faire.translator.client.entity_listeners.TranslationRequestSuppression
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import com.faire.users.FakeInternalMilestoneClientModule
import com.faire.vendor.braze.BrazeFakeModule
import com.faire.vendor.dnslookup.DNSLookupFakeModule
import com.faire.vendor.portkey.FakePortkeyModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import org.joda.money.CurrencyUnit.USD
import wisp.deployment.TESTING

internal object KickStartProductLocalizationTestModule : KAbstractModule() {
    override fun configure() {
        val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
        install(ConfigModule.create(CATALOGS_APP_NAME, config))

        install(FakeOkHttpClientModule)
        install(TestCatalogsLocalizationModule)
        install(CatalogsCommonModule())
        install(TestCatalogsBulkProductsClientsModule)
        install(
            Modules.override(CatalogsTranslationClientModule(bindRealAmazonTranslateModule = false))
                .with(TestLocalizationDynamoModule),
        )
        install(FakeTranslatorClientModule)
        install(DNSLookupFakeModule)
        install(FakePortkeyModule)
        install(TestCapabilitiesModule)
        bind<GptTranslationHandler>().to<StubGptTranslationHandler>()

        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = config.web,
                installJobPublisher = true,
                installExecutorJobPublisher = true,
                installSettings = true,
                installNoopStringTranslator = false,
            ),
        )

        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(CatalogsSchemaValidatorModule)

        install(TasksModule(ContainerType.DEVELOPMENT))
        install(TaskRunnerModule)
        install(CatalogsProductBuilderModule)
        install(FakeInternalImageClientModule)
        install(FakeInternalImageCropClientModule)
        install(FakeInternalMilestoneClientModule)
        install(FakeInternalBrandCatalogFlagClientModule)
        install(FakeInternalCatalogVerificationCheckClientModule)
        install(BrazeFakeModule)
        install(TestRpcAdminCommentCreatorModule)
        install(FakeBrandPenaltyRPCServiceClientModule)
        install(FakeInternalProductTaxProfilesClientModule)
        install(TestShopIntegrationClientModule())

        install(TestCatalogsProductsModule)
        install(TestCatalogsDbSearchModule)

        install(TestEventRecorderModule)
        install(ReplicatedEmployeesModule)
        install(TestAmazonS3Module)
        install(TestProductsWireCacheModule)
        install(FakeSessionsClientModule())
        install(TestSessionsJwtModule())

        install(TestTaxonomyFetcherModule)
        install(CatalogsDefaultTaxonomyTypeTestUtilModule)

        install(FakeSlackModule())

        bind<InternalOutgoingEmailServiceApi>().to<FakeInternalOutgoingEmailServiceApi>()
        bindSet<ResettableFake> { to<FakeInternalOutgoingEmailServiceApi>() }
        bind<OutgoingEmailSender>().to<OutgoingEmailClient>()

        install(
            TestBackendMachineLearningModule(
                useRealGradientBoostingModel = false,
            ),
        )

        bindSet<RedisBackedDataProvider<*, *>> { }
        bindSet<SeedMapFilter> { }

        install(TestCatalogsConversionRateRetrieverModule)
    }
}

@Singleton
internal class KickStartProductLocalizationTestProducts @Inject constructor(
    private val productBuilderProvider: Provider<ProductBuilder>,
    private val jobPublisher: TestJobPublisher,
    private val translatorClient: FakeTranslatorClient,
) {
    fun createPublishedProductWithListCustomization(brand: BrandEvent): Token<PRODUCT> {
        val product = TranslationRequestSuppression.runWithoutRequestingTranslations {
            productBuilderProvider.get()
                .addProductCustomization(
                    ProductCustomization(
                        type = CustomizationType.LIST,
                        fieldName = "Color",
                        instructions = "Choose a color",
                        active = true,
                        allowedValues = listOf(
                            ProductCustomizationAllowedValue(value_ = "Red"),
                            ProductCustomizationAllowedValue(value_ = "Blue"),
                        ),
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = USA_GEOCONSTRAINT,
                                additionalCharge = moneyOf(0, USD),
                            ),
                        ),
                    ),
                )
                .setLifecycleState(LifecycleState.PUBLISHED)
                .build(brand)
        }
        jobPublisher.clearJobs<RequestMachineTranslationJob>()
        translatorClient.clear()
        return product.token!!.toToken()
    }
}
