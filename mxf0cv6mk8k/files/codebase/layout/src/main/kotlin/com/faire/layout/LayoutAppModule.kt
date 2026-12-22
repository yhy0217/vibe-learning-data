package com.faire.layout

import com.faire.carts.client.CartsServiceClientModule
import com.faire.core.cache.MultiRegionCacheModuleConfiguration
import com.faire.core.experimental.DeepLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.inference.features.InferenceFeatureStoreClientModule
import com.faire.layout.migrating.LayoutServiceConstants
import com.faire.layout.money.LayoutConversionRateRetrieverModule
import com.faire.misk.DeploymentContext
import com.faire.misk.FaireMiskServiceModule
import com.faire.misk.authentication.ExternalServiceAuthModule
import com.faire.misk.isProdOrStaging
import com.faire.misk.persistence.CockroachDbModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_ONLY_VIA_JWT
import com.faire.misk.settings.FaireMiskSettingsModule
import com.faire.money.SandboxConversionRateRetrieverModule
import com.faire.retailers.client.RetailersServiceClientModule
import com.faire.search.SearchServiceClientModule
import com.faire.search.funnel.metrics.ActionScopedSearchRequestMetadataModule
import com.faire.search.funnel.metrics.DatadogOnlyFunnelMetricModule
import com.faire.search.settings.ProductTileGridSettingsModule
import com.faire.translations.OnDemandTranslatorModule
import com.faire.vendor.amazon.AmazonTranslateModule
import com.faire.vendor.amazon.FakeAmazonTranslateModule
import com.faire.vendor.portkey.PortkeyModule
import misk.config.ConfigModule

class LayoutAppModule(
    private val deploymentContext: DeploymentContext,
    private val config: LayoutAppConfig,
) : KAbstractModule() {
    override fun configure() {
        install(ConfigModule.create(LAYOUT_APP_NAME, config))

        install(ExternalServiceAuthModule())

        val multiRegionCacheModuleConfiguration = MultiRegionCacheModuleConfiguration.forRegion(deploymentContext.region)

        install(
            FaireMiskServiceModule(
                deploymentContext = deploymentContext,
                webConfig = config.web,
                serviceName = LAYOUT_APP_NAME,
                sessionsMode = READ_ONLY_VIA_JWT,
                installTaskPersistenceAndMonitoring = false, // Temporary turn off
                installConversionRateModule = false,
                installNoopStringTranslator = false,
                multiRegionCacheModuleConfiguration = multiRegionCacheModuleConfiguration,
            ),
        )

        install(
            FaireMiskSettingsModule(
                containerType = deploymentContext.containerType,
            ),
        )

        if (deploymentContext.containerType.isSandbox()) {
            install(SandboxConversionRateRetrieverModule)
        } else {
            install(LayoutConversionRateRetrieverModule)
        }

        if (deploymentContext.deployment.isProdOrStaging()) {
            install(DeepLearningModule(useRealCalculator = true))
        } else {
            install(DeepLearningModule(useRealCalculator = false))
        }

        install(LayoutAppCommonModule(config))
        install(CockroachDbModule())
        install(CartsServiceClientModule)
        install(SearchServiceClientModule)
        install(RetailersServiceClientModule)
        install(InferenceFeatureStoreClientModule)
        install(DatadogOnlyFunnelMetricModule)
        install(ActionScopedSearchRequestMetadataModule)
        install(ProductTileGridSettingsModule)
        if (deploymentContext.deployment.isProdOrStaging()) {
            install(AmazonTranslateModule)
        } else {
            install(FakeAmazonTranslateModule)
        }
        install(OnDemandTranslatorModule)
        install(PortkeyModule(LAYOUT_APP_NAME, portkeyRequestTimeout = PORTKEY_REQUEST_TIMEOUT_MS))
    }
    companion object {
        const val LAYOUT_APP_NAME = LayoutServiceConstants.LAYOUT_APP_NAME
        private const val PORTKEY_REQUEST_TIMEOUT_MS = "180000"
    }
}
