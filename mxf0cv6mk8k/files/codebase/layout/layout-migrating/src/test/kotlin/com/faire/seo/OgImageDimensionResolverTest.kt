package com.faire.seo

import com.faire.core.cache.CacheClient
import com.faire.core.cache.KeyValue
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val WIDTH = 1200
private const val HEIGHT = 630

@TagProductArea(ProductArea.SEO)
internal class OgImageDimensionResolverTest {

    private lateinit var mockServer: MockWebServer
    private lateinit var resolver: OgImageDimensionResolver
    private lateinit var positiveCache: LoadingCacheClient<String, OgImageDimensions>
    private val negativeCacheStore = mutableMapOf<String, Boolean>()
    private val negativeCacheReads = mutableListOf<String>()

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        mockServer = MockWebServer()
        mockServer.start()

        val negativeCache = mockk<CacheClient<String, Boolean>>(relaxed = true)
        every { negativeCache.get(any()) } answers {
            val key = firstArg<String>()
            negativeCacheReads.add(key)
            KeyValue(key = key, value = negativeCacheStore[key])
        }
        every { negativeCache.set(any<String>(), any<Boolean>()) } answers {
            negativeCacheStore[firstArg()] = secondArg()
            true
        }

        var batchLoader: ((Set<String>) -> Map<String, OgImageDimensions>)? = null
        positiveCache = mockk(relaxed = true)
        every { positiveCache.get(any<String>()) } answers {
            val key = firstArg<String>()
            batchLoader!!(setOf(key)).getValue(key)
        }

        val redisOnlyCacheProvider = mockk<RedisOnlyCacheProvider>(relaxed = true)
        every {
            redisOnlyCacheProvider.getRedisLoadingCache<Any, Any>(
                cacheName = any(),
                expireAfter = any(),
                valueTypeLiteral = any(),
                loader = any(),
                cacheSerializationPerformance = any(),
                productArea = any(),
                compression = any(),
                serializerFactory = any(),
            )
        } answers {
            @Suppress("UNCHECKED_CAST")
            batchLoader = arg<Any>(5) as (Set<String>) -> Map<String, OgImageDimensions>
            positiveCache as LoadingCacheClient<Any, Any>
        }
        every {
            redisOnlyCacheProvider.getRedisCache<Any, Any>(
                cacheName = any(),
                expireMillis = any(),
                valueTypeLiteral = any(),
                compression = any(),
                serializerFactory = any(),
                productArea = any(),
            )
        } returns (negativeCache as CacheClient<Any, Any>)

        resolver = OgImageDimensionResolver(
            okHttpClientBuilder = OkHttpClient.Builder(),
            redisOnlyCacheProvider = redisOnlyCacheProvider,
        )
    }

    @AfterEach
    fun tearDown() {
        mockServer.close()
        negativeCacheStore.clear()
    }

    @Test
    fun `resolves dimensions from fastly-io-info header`() {
        mockServer.enqueue(
            MockResponse(
                code = 200,
                headers = Headers.headersOf(
                    "fastly-io-info",
                    "ifsz=1068987 idim=1200x630 ifmt=jpeg ofsz=117691 odim=1200x630 ofmt=jpeg",
                ),
            ),
        )

        val result = resolver.resolve(mockServer.url("/test-image.jpeg").toString())

        assertThat(result).isNotNull()
        assertThat(result!!.width).isEqualTo(1200)
        assertThat(result.height).isEqualTo(630)
        assertThat(mockServer.takeRequest().method).isEqualTo("HEAD")
    }

    @Test
    fun `resolves dimensions when output differs from input via fit=bounds`() {
        mockServer.enqueue(
            MockResponse(
                code = 200,
                headers = Headers.headersOf(
                    "fastly-io-info",
                    "ifsz=1771660 idim=3022x2784 ifmt=jpeg ofsz=67664 odim=684x630 ofmt=jpeg",
                ),
            ),
        )

        val result = resolver.resolve(mockServer.url("/product.jpeg?width=1200&height=630&fit=bounds").toString())

        assertThat(result).isNotNull()
        assertThat(result!!.width).isEqualTo(684)
        assertThat(result.height).isEqualTo(630)
    }

    @Test
    fun `returns null for null url`() {
        val result = resolver.resolve(null)
        assertThat(result).isNull()
    }

    @Test
    fun `returns null when server returns error`() {
        mockServer.enqueue(MockResponse(code = 500))

        val result = resolver.resolve(mockServer.url("/bad-image.jpeg").toString())

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when fastly-io-info header is missing`() {
        mockServer.enqueue(MockResponse(code = 200))

        val result = resolver.resolve(mockServer.url("/non-fastly-image.jpeg").toString())

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when odim field is missing from header`() {
        mockServer.enqueue(
            MockResponse(
                code = 200,
                headers = Headers.headersOf(
                    "fastly-io-info",
                    "ifsz=1068987 idim=1200x630 ifmt=jpeg",
                ),
            ),
        )

        val result = resolver.resolve(mockServer.url("/partial-header.jpeg").toString())

        assertThat(result).isNull()
    }

    @Test
    fun `records failure in negative cache when HEAD request fails`() {
        mockServer.enqueue(MockResponse(code = 500))

        val url = mockServer.url("/failing-image.jpeg").toString()
        resolver.resolve(url)

        assertThat(negativeCacheStore).containsKey(url)
    }

    @Test
    fun `skips HEAD request when URL is in negative cache`() {
        val url = mockServer.url("/already-failed.jpeg").toString()
        negativeCacheStore[url] = true

        val result = resolver.resolve(url)

        assertThat(result).isNull()
        assertThat(mockServer.requestCount).isEqualTo(0)
    }

    @Test
    fun `does not refetch a failed URL while it is in the negative cache`() {
        mockServer.enqueue(MockResponse(code = 500))
        val url = mockServer.url("/failing-image.jpeg").toString()

        assertThat(resolver.resolve(url)).isNull()
        assertThat(negativeCacheStore).containsEntry(url, true)

        assertThat(resolver.resolve(url)).isNull()
        assertThat(mockServer.requestCount).isEqualTo(1)
    }

    @Test
    fun `positive cache hit does not read the negative cache`() {
        val url = mockServer.url("/cached-image.jpeg").toString()
        val dimensions = OgImageDimensions(width = WIDTH, height = HEIGHT)
        every { positiveCache.get(url) } returns dimensions

        val result = resolver.resolve(url)

        assertThat(result).isEqualTo(dimensions)
        assertThat(negativeCacheReads).isEmpty()
        assertThat(mockServer.requestCount).isEqualTo(0)
    }

    @Test
    fun `negative cache hit does not log a warning`() {
        val url = mockServer.url("/already-failed.jpeg").toString()
        negativeCacheStore[url] = true

        val result = resolver.resolve(url)

        assertThat(result).isNull()
        assertThat(TestWarningAppender.takeLastEntriesContaining { it.metadata["url"] == url }).isEmpty()
        assertThat(mockServer.requestCount).isEqualTo(0)
    }

    @Test
    fun `unexpected missing cache value still logs a warning`() {
        val url = mockServer.url("/unexpected-cache-failure.jpeg").toString()
        val failure = NoSuchElementException("Unexpected cache failure")
        every { positiveCache.get(url) } throws failure

        val result = resolver.resolve(url)

        assertThat(result).isNull()
        assertThat(TestWarningAppender.takeLastEntriesContaining { it.metadata["url"] == url })
            .singleElement()
            .satisfies { entry ->
                with(entry) {
                    assertThat(message).isEqualTo("Failed to resolve OG image dimensions from cache")
                    assertThat(throwable).isSameAs(failure)
                }
            }
    }
}
