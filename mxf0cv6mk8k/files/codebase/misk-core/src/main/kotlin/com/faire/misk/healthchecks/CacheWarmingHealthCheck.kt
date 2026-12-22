package com.faire.misk.healthchecks

import com.faire.core.cache.CacheWarmingService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.healthchecks.HealthCheck
import misk.healthchecks.HealthStatus

@Singleton
internal class CacheWarmingHealthCheck @Inject constructor(
    private val cacheWarmingService: CacheWarmingService,
) : HealthCheck {
    override fun status(): HealthStatus {
        return if (cacheWarmingService.isCacheWarmingComplete()) {
            HealthStatus.healthy("cache warming complete")
        } else {
            HealthStatus.unhealthy("cache warming in progress")
        }
    }
}
