package com.faire.misk.common

import com.faire.core.cache.CacheWarmingService
import com.faire.core.cache.MustFinishCacheWarmer
import com.faire.core.env.ServiceName
import com.faire.core.lifecycle.StartingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.healthchecks.CacheWarmingHealthCheck
import com.faire.misk.isProdOrStaging
import misk.healthchecks.HealthCheck
import wisp.deployment.Deployment

internal class FaireMiskServiceAdapterModule(
    private val appName: String,
    private val deployment: Deployment,
) : KAbstractModule() {
    override fun configure() {
        bindSet<MustFinishCacheWarmer> {}

        bind<ServiceName>().toInstance(ServiceName(appName))

        install(FaireMiskCommonModule())

        install(StartingServiceModule<CacheWarmingService>())

        // Same as monolith
        if (deployment.isProdOrStaging()) {
            multibind<HealthCheck>().to<CacheWarmingHealthCheck>()
        }
    }
}
