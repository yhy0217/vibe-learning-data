package com.faire.search.producers

import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.CacheClient
import com.faire.core.cache.KeyValue
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.cache.serialization.serializers.ProtoSerializer
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.localization.LocaleKey
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.search.SearchQueryProcessingClient
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture

@TagProductArea(ProductArea.SEARCH)
internal class ProcessQueryTextResponseCacheTest {
    private val retailerToken: Token<RETAILER> = "r_1".toToken()
    private val otherRetailerToken: Token<RETAILER> = "r_2".toToken()

    private val redisEntries = mutableMapOf<Any?, ProcessQueryTextResponse>()
    private val redisCache = mockk<CacheClient<Any, ProcessQueryTextResponse>>()
    private val redisOnlyCacheProvider = mockk<RedisOnlyCacheProvider>()
    private val searchClient = mockk<SearchQueryProcessingClient>()
    private val retailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val requestInformation = mockk<RequestInformation>()
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>>()

    private var searchCallCount = 0
    private var cacheReadCount = 0
    private val disableQueryRewriteCalls = mutableListOf<Boolean>()

    private lateinit var cache: ProcessQueryTextResponseCache

    @BeforeEach
    fun setUp() {
        every { redisCache.get(any()) } answers {
            cacheReadCount++
            KeyValue(firstArg(), redisEntries[firstArg()])
        }
        every { redisCache.setAsync(any(), any(), any()) } answers {
            redisEntries[firstArg()] = secondArg()
            CompletableFuture.completedFuture(true)
        }
        every {
            redisOnlyCacheProvider.getRedisCache<Any, ProcessQueryTextResponse>(
                cacheName = any(),
                expireMillis = any(),
                valueTypeLiteral = any(),
                compression = any(),
                serializerFactory = any(),
                productArea = any(),
            )
        } returns redisCache
        every { searchClient.processQueryText(any(), any(), any(), any(), any(), any(), any()) } answers {
            searchCallCount++
            disableQueryRewriteCalls += arg<Boolean>(6)
            ProcessQueryTextResponse(rawQueryText = "call-$searchCallCount", detectedInputType = arg(4))
        }
        every { retailerTokenProvider.getIfInScope() } returns RetailerToken(retailerToken)
        every { requestInformation.isPerfDarkReads } returns false
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH

        cache = ProcessQueryTextResponseCache(
            redisOnlyCacheProvider = redisOnlyCacheProvider,
            protoSerializerFactory = ProtoSerializer.Factory(),
            searchClient = searchClient,
            retailerTokenProvider = retailerTokenProvider,
            requestInformationProvider = requestInformationProvider,
            localeKeyProvider = localeKeyProvider,
        )
    }

    @Test
    fun `same key twice calls search once and ignores request id`() {
        val first = processQueryText(requestId = "request-1")
        val second = processQueryText(requestId = "request-2")

        assertThat(second).isEqualTo(first)
        assertThat(searchCallCount).isEqualTo(1)
    }

    @Test
    fun `null and false doQuerySpellCheck share an entry`() {
        processQueryText(doQuerySpellCheck = null)
        processQueryText(doQuerySpellCheck = false)

        assertThat(searchCallCount).isEqualTo(1)
    }

    @Test
    fun `rewrite opt out uses a separate cache entry and reaches Search`() {
        processQueryText(disableQueryRewrite = false)
        processQueryText(disableQueryRewrite = false)
        processQueryText(disableQueryRewrite = true)
        processQueryText(disableQueryRewrite = true)

        assertThat(searchCallCount).isEqualTo(2)
        assertThat(disableQueryRewriteCalls).containsExactly(false, true)
    }

    @Test
    fun `referrer and input type share an entry and echo the caller's input type`() {
        processQueryText(inputType = SearchInputType.SEARCH_INPUT_TYPE_TEXT)
        val result = processQueryText(
            referrerType = SearchRequestReferrerType.NONE,
            inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
        )

        assertThat(searchCallCount).isEqualTo(1)
        assertThat(result.detectedInputType).isEqualTo(SearchInputType.SEARCH_INPUT_TYPE_MISSION)
    }

    @Test
    fun `each key field gets its own entry`() {
        processQueryText()
        processQueryText(doQuerySpellCheck = false)
        processQueryText(skipQueryTranslation = true)
        processQueryText(disableQueryRewrite = true)
        every { localeKeyProvider.get() } returns LocaleKey.FRENCH
        processQueryText()
        every { retailerTokenProvider.getIfInScope() } returns RetailerToken(otherRetailerToken)
        processQueryText()

        assertThat(searchCallCount).isEqualTo(6)
    }

    @Test
    fun `dark read bypasses the cache`() {
        every { requestInformation.isPerfDarkReads } returns true

        assertBypassesCache()
    }

    @Test
    fun `logged out request bypasses the cache`() {
        every { retailerTokenProvider.getIfInScope() } returns null

        assertBypassesCache()
    }

    @Test
    fun `request outside action scope bypasses the cache`() {
        every { requestInformationProvider.getIfInScope() } returns null

        assertBypassesCache()
    }

    @Test
    fun `search failure propagates and is not cached`() {
        every {
            searchClient.processQueryText(any(), any(), any(), any(), any(), any(), any())
        } throws IllegalStateException("search failed") andThenAnswer {
            searchCallCount++
            ProcessQueryTextResponse(rawQueryText = "recovered")
        }

        val failure = runCatching { processQueryText() }.exceptionOrNull()
        val result = processQueryText()

        assertThat(failure).isInstanceOf(IllegalStateException::class.java)
        assertThat(result.rawQueryText).isEqualTo("recovered")
    }

    private fun assertBypassesCache() {
        processQueryText()
        processQueryText()

        assertThat(searchCallCount).isEqualTo(2)
        assertThat(cacheReadCount).isEqualTo(0)
    }

    private fun processQueryText(
        requestId: String = "request-id",
        doQuerySpellCheck: Boolean? = true,
        skipQueryTranslation: Boolean = false,
        disableQueryRewrite: Boolean = false,
        referrerType: SearchRequestReferrerType? = null,
        inputType: SearchInputType? = null,
    ): ProcessQueryTextResponse {
        return cache.processQueryText(
            requestId = requestId,
            query = "candles",
            doQuerySpellCheck = doQuerySpellCheck,
            referrerType = referrerType,
            inputType = inputType,
            skipQueryTranslation = skipQueryTranslation,
            disableQueryRewrite = disableQueryRewrite,
        )
    }
}
