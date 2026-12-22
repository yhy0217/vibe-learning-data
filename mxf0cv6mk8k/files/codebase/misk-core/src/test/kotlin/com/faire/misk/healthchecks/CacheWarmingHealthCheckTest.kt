package com.faire.misk.healthchecks

import com.faire.core.cache.CacheWarmingService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CACHING)
internal class CacheWarmingHealthCheckTest {
    private val cacheWarmingService = mockk<CacheWarmingService>()
    private val healthCheck = CacheWarmingHealthCheck(cacheWarmingService)

    @Test
    fun `returns unhealthy when cache warming is not complete`() {
        every { cacheWarmingService.isCacheWarmingComplete() } returns false

        assertThat(healthCheck.status().isHealthy).isFalse()
    }

    @Test
    fun `returns healthy when cache warming is complete`() {
        every { cacheWarmingService.isCacheWarmingComplete() } returns true

        assertThat(healthCheck.status().isHealthy).isTrue()
    }
}
