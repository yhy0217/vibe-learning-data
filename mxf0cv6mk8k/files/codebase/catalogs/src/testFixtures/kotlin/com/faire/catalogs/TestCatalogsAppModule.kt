package com.faire.catalogs

import com.faire.brand.catalog.client.FakeInternalBrandCatalogFlagClientModule
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.catalog_verification.client.FakeInternalCatalogVerificationCheckClientModule
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.bulk_products.TestCatalogsBulkProductsClientsModule
import com.faire.catalogs.localization.TestCatalogsLocalizationModule
import com.faire.catalogs.money.TestCatalogsConversionRateRetrieverModule
import com.faire.catalogs.pricing_parity.brand_penalty.FakeBrandPenaltyRPCServiceClientModule
import com.faire.catalogs.products.GetBatchResultsAction
import com.faire.catalogs.products.GetBatchStatusAction
import com.faire.catalogs.products.TestCatalogsDbSearchModule
import com.faire.catalogs.products.TestCatalogsProductsModule
import com.faire.catalogs.products.TestProductsWireCacheModule
import com.faire.catalogs.taxonomy.CatalogsDefaultTaxonomyTypeTestUtilModule
import com.faire.catalogs.test.CatalogsProductBuilderModule
import com.faire.catalogs.test.users.UserTesterModule
import com.faire.catalogs.translations.CatalogsTranslationClientModule
import com.faire.category.CategoryTreeService
import com.faire.category.FakeCategoryTreeService
import com.faire.common.test.ResettableFake
import com.faire.core.env.ContainerType
import com.faire.core.jobqueue.SeedMapFilter
import com.faire.core.localization.persistence.TestLocalizationCachingDynamoModule
import com.faire.core.machine_learning.TestBackendMachineLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.employees.ReplicatedEmployeesModule
import com.faire.core.session.jwt.TestSessionsJwtModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.email.OutgoingEmailSender
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.email.client.InternalOutgoingEmailServiceApi
import com.faire.email.client.OutgoingEmailClient
import com.faire.events.TestEventRecorderModule
import com.faire.flare.s2s.FakeFlareS2SServiceClientModule
import com.faire.image_crop.FakeInternalImageCropClientModule
import com.faire.images.FakeInternalImageClientModule
import com.faire.internal_service.TestRpcAdminCommentCreatorModule
import com.faire.misk.authentication.ExternalServiceAuthModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.validation.ValidationModule
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.owned_tokens.OwnedTokenModule
import com.faire.persistence.TestCockroachDbModuleFactory
import com.faire.scenario.TestScenarioModule
import com.faire.sessions.FakeSessionsClientModule
import com.faire.shop_integration.client.TestShopIntegrationClientModule
import com.faire.slack.FakeSlackModule
import com.faire.tasks.TaskRunnerModule
import com.faire.tasks.TasksModule
import com.faire.tax.FakeInternalProductTaxProfilesClientModule
import com.faire.taxonomy.TestTaxonomyFetcherModule
import com.faire.translations.GptTranslationHandler
import com.faire.translations.StubGptTranslationHandler
import com.faire.translator.client.FakeTranslatorClientModule
import com.faire.users.FakeInternalMilestoneClientModule
import com.faire.users.FakeInternalUserInformationClientModule
import com.faire.vendor.braze.BrazeFakeModule
import com.faire.vendor.dnslookup.DNSLookupFakeModule
import com.faire.vendor.portkey.FakePortkeyModule
import com.google.inject.util.Modules
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.inject.ReusableTestModule
import misk.web.WebActionModule
import wisp.deployment.TESTING

object TestCatalogsAppModule : ReusableTestModule() {
    override fun configure() {
        install(TestCatalogsAppBaseModule)
    }
}

private object TestCatalogsAppBaseModule : KAbstractModule() {
    override fun configure() {
        val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
        install(ConfigModule.create(CATALOGS_APP_NAME, config))
        install(OwnedTokenModule)
        install(ValidationModule())

        install(FakeOkHttpClientModule)
        install(TestCatalogsHttpClientBuilderModule)
        install(TestCatalogsLocalizationModule)
        install(Modules.override(CatalogsCommonModule()).with(FakeFlareS2SServiceClientModule))
        install(
            Modules.override(CatalogsTranslationClientModule(bindRealAmazonTranslateModule = false))
                .with(TestLocalizationCachingDynamoModule),
        )
        install(FakeTranslatorClientModule)
        install(DNSLookupFakeModule)
        install(FakePortkeyModule)
        install(TestCapabilitiesModule)
        bind<GptTranslationHandler>().to<StubGptTranslationHandler>()

        install(ExternalServiceAuthModule())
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

        install(TestCockroachDbModuleFactory.create(CATALOGS_APP_NAME))
        install(CatalogsSchemaValidatorModule)

        install(TasksModule(ContainerType.DEVELOPMENT))
        install(TaskRunnerModule)
        install(UserTesterModule)
        install(CatalogsProductBuilderModule)
        install(FakeInternalImageClientModule)
        install(FakeInternalImageCropClientModule)
        install(FakeInternalMilestoneClientModule)
        install(TestCatalogsBulkProductsClientsModule)
        install(FakeInternalBrandCatalogFlagClientModule)
        install(FakeInternalCatalogVerificationCheckClientModule)
        install(BrazeFakeModule)
        install(TestRpcAdminCommentCreatorModule)
        install(FakeBrandPenaltyRPCServiceClientModule)
        install(FakeInternalProductTaxProfilesClientModule)
        install(FakeInternalUserInformationClientModule)
        install(TestShopIntegrationClientModule())

        install(TestCatalogsProductsModule)
        install(TestCatalogsDbSearchModule)

        install(TestEventRecorderModule)
        install(ReplicatedEmployeesModule)
        install(TestAmazonS3Module)
        install(TestScenarioModule)
        install(TestProductsWireCacheModule)
        install(FakeSessionsClientModule())
        install(TestSessionsJwtModule())

        install(TestTaxonomyFetcherModule)
        install(CatalogsDefaultTaxonomyTypeTestUtilModule)

        bind<CategoryTreeService>().toInstance(FakeCategoryTreeService())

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

        install(WebActionModule.create<GetBatchResultsAction>())
        install(WebActionModule.create<GetBatchStatusAction>())

        install(TestCatalogsConversionRateRetrieverModule)
    }
}
