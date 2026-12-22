package com.faire.homepage.critical_restocks

import com.faire.core.cache.CacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksDlv2ScoresCache.CachedScores
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.RETAILER_TOKEN
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CompletableFuture

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDlv2ScoresCacheTest {
    private val client = mockk<CacheClient<String, CachedScores>>()
    private val provider = mockk<RedisOnlyCacheProvider> {
        every {
            getWithCaffeineCompatibility<String, CachedScores>(any(), any(), any(), any(), any(), any(), any())
        } returns client
    }
    private val cache = CriticalRestocksDlv2ScoresCache(provider)
    private val scores = CriticalRestocksTestData.products(3).associateWith { 0.5 }

    @Test
    fun `a failed asynchronous write or clear is swallowed`() {
        every { client.setAsync(any(), any(), any()) } returns CompletableFuture.failedFuture(IllegalStateException("redis"))
        every { client.deleteAsync(any<String>()) } returns CompletableFuture.failedFuture(IllegalStateException("redis"))

        assertThatCode { cache.put(RETAILER_TOKEN, NOW, scores) }.doesNotThrowAnyException()
        assertThatCode { cache.clear(RETAILER_TOKEN, NOW) }.doesNotThrowAnyException()
    }

    @Test
    fun `a write or clear that throws before reaching redis is swallowed`() {
        every { client.setAsync(any(), any(), any()) } throws IllegalStateException("serialization")
        every { client.deleteAsync(any<String>()) } throws IllegalStateException("redis")

        assertThatCode { cache.put(RETAILER_TOKEN, NOW, scores) }.doesNotThrowAnyException()
        assertThatCode { cache.clear(RETAILER_TOKEN, NOW) }.doesNotThrowAnyException()
    }

    @Test
    fun `put keys by retailer and dueScoresComputedAt and forwards the ttl override`() {
        var capturedKey: String? = null
        var capturedTtl: Duration? = null
        every { client.setAsync(any(), any(), any()) } answers {
            capturedKey = firstArg()
            capturedTtl = thirdArg()
            CompletableFuture.completedFuture(true)
        }

        cache.put(RETAILER_TOKEN, NOW, scores, Duration.ofHours(12))

        assertThat(capturedKey).isEqualTo("${RETAILER_TOKEN.id}:${NOW.millis}")
        assertThat(capturedTtl).isEqualTo(Duration.ofHours(12))
    }
}
