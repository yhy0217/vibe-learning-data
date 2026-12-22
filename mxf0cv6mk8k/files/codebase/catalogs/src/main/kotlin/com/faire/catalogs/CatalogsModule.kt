package com.faire.catalogs

import com.faire.brand.RealInternalBrandProductCountsClientModule
import com.faire.brand.RealInternalBrandStateClientModule
import com.faire.brand.RealInternalBrandTaxRatesClientModule
import com.faire.brand.RealInternalBulkImportExportEmailClientModule
import com.faire.brand.RealInternalProductArrangementClientModule
import com.faire.brand.catalog.client.RealInternalBrandCatalogFlagClientModule
import com.faire.brand.catalog.client.RealInternalBrandCatalogUpdateRequisitionClientModule
import com.faire.brand.valuesegments.AudienceProfileBrandHvhpFlagProviderModule
import com.faire.catalog_verification.client.RealInternalCatalogVerificationCheckClientModule
import com.faire.catalogs.admin_restock.AdminRestockWebActionsModule
import com.faire.catalogs.false_oos.FalseOosWebActionsModule
import com.faire.catalogs.localization.CatalogsGptTranslationHandlerModule
import com.faire.catalogs.localization.CatalogsLocalizationModule
import com.faire.catalogs.money.CatalogsConversionRateRetrieverModule
import com.faire.catalogs.post_transaction_work.PostTransactionWorkModule
import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueModule
import com.faire.catalogs.post_transaction_work.backfill.PostTransactionWorkReEnqueueBackfillModule
import com.faire.catalogs.post_transaction_work.kafka_pilot.PtwKafkaShadowModule
import com.faire.catalogs.pricing_parity.brand_penalty.BrandPenaltyRPCServiceClientModule
import com.faire.catalogs.products.CatalogsProductSearchModule
import com.faire.catalogs.products.ProductsWireCacheModule
import com.faire.catalogs.products.search.CatalogsElasticsearchModule
import com.faire.catalogs.products.service.BackInStockNotificationWorkQueue
import com.faire.catalogs.products.tax.classification.AmtccClassificationUploadCronModule
import com.faire.catalogs.search.CatalogsElasticsearchPrimaryClusterModule
import com.faire.catalogs.translations.CatalogsTranslationClientModule
import com.faire.catalogs.web_bridge.WebBridgeModule
import com.faire.core.event.integration.BackendEventProcessingApiCallerModule
import com.faire.core.http.OkHttpClientModule
import com.faire.core.localization.BackfillTranslatorClientModule
import com.faire.core.localization.TranslatorClientModule
import com.faire.core.machine_learning.CoreMachineLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.employees.ReplicatedEmployeesModule
import com.faire.documents.RealInternalDocumentClientModule
import com.faire.email.client.BackendOutgoingEmailApiModule
import com.faire.events.EventRecorderModule
import com.faire.image_crop.RealInternalImageCropClientModule
import com.faire.images.RealInternalImageClientModule
import com.faire.misk.DeploymentContext
import com.faire.misk.FaireMiskServiceModule
import com.faire.misk.authentication.ExternalServiceAuthModule
import com.faire.misk.isProdOrStaging
import com.faire.misk.persistence.CockroachDbModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_ONLY_VIA_JWT
import com.faire.money.SandboxConversionRateRetrieverModule
import com.faire.settings.CoreMutableSettingsModule
import com.faire.shop_integration.client.ShopIntegrationClientModule
import com.faire.slack.FakeSlackModule
import com.faire.slack.SlackModule
import com.faire.tax.RealInternalProductTaxProfileClientModule
import com.faire.users.RealInternalMilestoneClientModule
import com.faire.users.RealInternalUserIdentityClientModule
import com.faire.users.RealInternalUserInformationClientModule
import com.faire.users.RpcAdminCommentCreatorModule
import com.faire.vendor.braze.BrazeModule
import com.faire.vendor.dnslookup.DNSLookupModule
import com.faire.vendor.portkey.PortkeyModule
import com.faire.webserver.websocket.WebSocketsModule
import misk.config.ConfigModule

// 75 seconds. Matches the default that DescriptionRecommendationGptClient and the AI Bridge
// GPT translation handler historically used; see GptTranslationHandlerModule in core-translations.
private const val PORTKEY_REQUEST_TIMEOUT_MS = "75000"

class CatalogsModule(
    private val deploymentContext: DeploymentContext,
    private val config: CatalogsAppConfig,
) : KAbstractModule() {
    override fun configure() {
        install(ConfigModule.create(CATALOGS_APP_NAME, config))

        install(ExternalServiceAuthModule())
        install(
            FaireMiskServiceModule(
                deploymentContext = deploymentContext,
                webConfig = config.web,
                serviceName = CATALOGS_APP_NAME,
                sessionsMode = READ_ONLY_VIA_JWT,
                installNoopStringTranslator = false,
                installTaskPersistenceAndMonitoring = true,
                installConversionRateModule = false,
                useTickedJobsInStagingAndProd = true,
            ),
        )
        install(AudienceProfileBrandHvhpFlagProviderModule)

        // needed temporarily for the ProductServiceSourceChecker, can be removed once we are no longer
        // automatically bucketing new brands into catalogs as SoT
        install(CoreMutableSettingsModule)

        install(EventRecorderModule)
        install(CockroachDbModule())

        install(ProductsWireCacheModule)
        install(CatalogsLocalizationModule)
        install(CatalogsCommonModule())
        install(PtwKafkaShadowModule(runJobs = deploymentContext.containerType.runJobs))
        install(FalseOosWebActionsModule)
        install(AdminRestockWebActionsModule)
        install(AmtccClassificationUploadCronModule)
        install(CoreMachineLearningModule)
        install(RealInternalBrandProductCountsClientModule)
        install(RealInternalBrandStateClientModule)
        install(RealInternalBrandTaxRatesClientModule)
        install(RealInternalBulkImportExportEmailClientModule)
        install(RealInternalProductArrangementClientModule)
        install(RealInternalDocumentClientModule)
        install(RealInternalImageClientModule)
        install(RealInternalImageCropClientModule)
        install(RealInternalMilestoneClientModule)
        install(RealInternalUserIdentityClientModule)
        install(RealInternalUserInformationClientModule)
        install(RealInternalBrandCatalogFlagClientModule)
        install(RealInternalCatalogVerificationCheckClientModule)
        install(RealInternalBrandCatalogUpdateRequisitionClientModule)
        install(ReplicatedEmployeesModule)
        install(BackendOutgoingEmailApiModule(config = config.faire_api))
        install(BackendEventProcessingApiCallerModule(faireApiConfig = config.faire_api))
        install(RealInternalProductTaxProfileClientModule)
        install(RpcAdminCommentCreatorModule)
        install(BrandPenaltyRPCServiceClientModule)
        install(DNSLookupModule)
        install(WebSocketsModule)
        install(ShopIntegrationClientModule())
        if (deploymentContext.containerType.isSandbox()) {
            install(SandboxConversionRateRetrieverModule)
        } else {
            install(CatalogsConversionRateRetrieverModule)
        }
        install(
            CatalogsTranslationClientModule(
                bindRealAmazonTranslateModule = deploymentContext.deployment.isProdOrStaging(),
            ),
        )
        install(TranslatorClientModule)
        install(BackfillTranslatorClientModule)
        // Bind GptTranslationHandler to a catalogs-local Portkey-backed router. Needs the standalone
        // PortkeyModule install below; the same PortkeyClient also serves
        // DescriptionRecommendationGptClient.
        install(CatalogsGptTranslationHandlerModule)
        install(PortkeyModule(CATALOGS_APP_NAME, portkeyRequestTimeout = PORTKEY_REQUEST_TIMEOUT_MS))
        install(OkHttpClientModule)
        install(BrazeModule)

        // Bind SlackClient implementation. Use the real Slack module for prod/staging deployments and
        // a fake in all other environments to avoid requiring Slack credentials locally.
        if (deploymentContext.deployment.isReal) {
            install(SlackModule())
        } else {
            install(FakeSlackModule())
        }

        install(PostTransactionWorkModule(runJobs = deploymentContext.containerType.runJobs))
        install(PostTransactionWorkReEnqueueBackfillModule)
        install(PostTransactionWorkQueueModule(BackInStockNotificationWorkQueue))
        install(CatalogsProductSearchModule)
        install(CatalogsElasticsearchModule)
        install(CatalogsElasticsearchPrimaryClusterModule)

        // Install web-bridge (actions + jobs + tasks)
        install(WebBridgeModule)
    }

    companion object {
        const val CATALOGS_APP_NAME = "catalogs"
    }
}
