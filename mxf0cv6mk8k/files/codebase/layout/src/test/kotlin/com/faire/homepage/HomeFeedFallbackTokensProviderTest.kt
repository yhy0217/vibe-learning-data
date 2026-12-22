package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineConfigOverride
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.FakeCaffeineProvider
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.gson.adapters.TokenTypeAdapter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.time.TestClock
import com.faire.product.ProductsCache
import com.faire.proto.data.Product
import com.faire.retailers.BestSellersProductsDataProvider
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.LoadingCache
import com.google.gson.GsonBuilder
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val CONCURRENT_REQUESTS = 8
private const val WAIT_SECONDS = 10L

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedFallbackTokensProviderTest {
    private val bestSellersProductsDataProvider = mockk<BestSellersProductsDataProvider>()
    private val productsCache = mockk<ProductsCache>()
    private val clock = TestClock()
    private val lookupCount = AtomicInteger()

    private lateinit var provider: HomeFeedFallbackTokensProvider

    @BeforeEach
    fun setUp() {
        Logger.setInstances(
            env = FakeEnv(Env.TEST),
            clock = Clock(),
            gson = null,
            externalLoggerFactories = setOf(TestWarningAppender.getFactory()),
            logMetadataEnhancer = null,
        )
        TestWarningAppender.reset()
        provider = HomeFeedFallbackTokensProvider(
            bestSellersProductsDataProvider = bestSellersProductsDataProvider,
            productsCache = productsCache,
            clock = clock,
            caffeineProvider = TickingSerdeCaffeineProvider(clock),
        )
    }

    @AfterEach
    fun tearDown() {
        TestWarningAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `getEligibleTokens drops stale tokens and validates only once for all callers`() {
        val staleDeletedToken = "p_deleted".toToken<TokenType.PRODUCT>()
        val staleNotForSaleToken = "p_not_for_sale".toToken<TokenType.PRODUCT>()
        val eligibleTokens = tokens("p_1", "p_2")
        every { bestSellersProductsDataProvider.get() } returns eligibleTokens + staleDeletedToken + staleNotForSaleToken
        stubLookup {
            eligibleTokens.associateWith { product(it) } + mapOf(
                staleNotForSaleToken to product(staleNotForSaleToken, saleState = Product.State.SALES_PAUSED),
            )
        }

        val results = (1..3).map { provider.getEligibleTokens() }

        assertThat(results).allSatisfy { assertThat(it).containsExactlyInAnyOrderElementsOf(eligibleTokens) }
        assertThat(lookupCount.get()).isEqualTo(1)
        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("Dropped stale best sellers fallback tokens")
            assertThat(metadata).containsEntry(CustomLogDetails.key("staleCount"), 2)
            assertThat(metadata[CustomLogDetails.key("staleTokensSample")] as List<*>)
                .containsExactlyInAnyOrder(staleDeletedToken.id, staleNotForSaleToken.id)
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `getEligibleTokens validates in bounded batches and samples the stale tokens it logs`() {
        val allTokens = (1..1200).mapToSet { "p_$it".toToken<TokenType.PRODUCT>() }
        val staleTokens = allTokens.take(100).toSet()
        val batchSizes = mutableListOf<Int>()
        every { bestSellersProductsDataProvider.get() } returns allTokens
        stubLookup { batch ->
            batchSizes.add(batch.size)
            batch.associateWith { token ->
                product(token, saleState = if (token in staleTokens) Product.State.SALES_PAUSED else Product.State.FOR_SALE)
            }
        }

        val eligibleTokens = provider.getEligibleTokens()

        assertThat(eligibleTokens).isEqualTo(allTokens - staleTokens)
        assertThat(batchSizes).containsExactly(500, 500, 200)
        with(TestWarningAppender.takeEntries().single()) {
            assertThat(metadata).containsEntry(CustomLogDetails.key("staleCount"), 100)
            assertThat(metadata[CustomLogDetails.key("staleTokensSample")] as List<*>).hasSize(10)
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `getEligibleTokens serves unfiltered tokens and backs off when validation fails`() {
        val allTokens = tokens("p_1", "p_2")
        val lookupFailure = IllegalStateException("products cache unavailable")
        every { bestSellersProductsDataProvider.get() } returns allTokens
        stubLookup { throw lookupFailure }

        val results = (1..3).map { provider.getEligibleTokens() }

        assertThat(results).allSatisfy { assertThat(it).isEqualTo(allTokens) }
        assertThat(lookupCount.get()).isEqualTo(1)
        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("Failed to validate best sellers fallback tokens, serving unfiltered")
            assertThat(throwable).isSameAs(lookupFailure)
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `getEligibleTokens logs a validation failure once when concurrent requests share it`() {
        val allTokens = tokens("p_1", "p_2")
        val requestsStarted = CountDownLatch(CONCURRENT_REQUESTS)
        val releaseLookup = CountDownLatch(1)
        every { bestSellersProductsDataProvider.get() } returns allTokens
        stubLookup {
            check(releaseLookup.await(WAIT_SECONDS, TimeUnit.SECONDS)) { "lookup was never released" }
            throw IllegalStateException("products cache unavailable")
        }
        val executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS)

        val results = try {
            val futures = (1..CONCURRENT_REQUESTS).map {
                executor.submit<Set<Token<TokenType.PRODUCT>>> {
                    requestsStarted.countDown()
                    provider.getEligibleTokens()
                }
            }
            assertThat(requestsStarted.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue()
            releaseLookup.countDown()
            futures.map { it.get(WAIT_SECONDS, TimeUnit.SECONDS) }
        } finally {
            releaseLookup.countDown()
            executor.shutdownNow()
        }

        assertThat(results).allSatisfy { assertThat(it).isEqualTo(allTokens) }
        assertThat(lookupCount.get()).isEqualTo(1)
        assertThat(TestWarningAppender.takeEntries()).hasSize(1)
    }

    @Test
    fun `getEligibleTokens validates again once the failure back off has elapsed`() {
        val allTokens = tokens("p_1", "p_2", "p_3")
        val recoveredTokens = tokens("p_1")
        var lookupSucceeds = false
        every { bestSellersProductsDataProvider.get() } returns allTokens
        stubLookup {
            if (!lookupSucceeds) throw IllegalStateException("products cache unavailable")
            recoveredTokens.associateWith { product(it) }
        }
        provider.getEligibleTokens()

        clock.advance(Duration.ofMinutes(2))
        lookupSucceeds = true

        assertThat(provider.getEligibleTokens()).isEqualTo(recoveredTokens)
        assertThat(provider.getEligibleTokens()).isEqualTo(recoveredTokens)
        assertThat(lookupCount.get()).isEqualTo(2)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `getEligibleTokens gives up and serves unfiltered tokens when validation exceeds its time budget`() {
        val allTokens = (1..1200).mapToSet { "p_$it".toToken<TokenType.PRODUCT>() }
        every { bestSellersProductsDataProvider.get() } returns allTokens
        stubLookup { batch ->
            clock.advance(Duration.ofSeconds(3))
            batch.associateWith { product(it) }
        }

        val results = (1..3).map { provider.getEligibleTokens() }

        assertThat(results).allSatisfy { assertThat(it).isEqualTo(allTokens) }
        assertThat(lookupCount.get()).isEqualTo(2)
        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("Failed to validate best sellers fallback tokens, serving unfiltered")
            assertThat(throwable)
                .isInstanceOf(IllegalStateException::class.java)
                .hasMessage("Validating best sellers fallback tokens exceeded PT5S")
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `getEligibleTokens keeps the validated tokens and stops looking up while a refresh keeps failing`() {
        val allTokens = tokens("p_1", "p_2", "p_3")
        val validatedTokens = tokens("p_1", "p_2")
        val recoveredTokens = tokens("p_1", "p_3")
        var lookupResult: Set<Token<TokenType.PRODUCT>>? = validatedTokens
        every { bestSellersProductsDataProvider.get() } returns allTokens
        stubLookup {
            val result = lookupResult ?: throw IllegalStateException("products cache unavailable")
            result.associateWith { product(it) }
        }
        assertThat(provider.getEligibleTokens()).isEqualTo(validatedTokens)
        TestWarningAppender.reset()
        lookupResult = null

        clock.advance(Duration.ofMinutes(16))
        val failingResults = (1..5).map { provider.getEligibleTokens() }

        assertThat(failingResults).allSatisfy { assertThat(it).isEqualTo(validatedTokens) }
        assertThat(lookupCount.get()).isEqualTo(2)
        assertThat(TestWarningAppender.takeEntries()).hasSize(1)

        clock.advance(Duration.ofMinutes(2))
        lookupResult = recoveredTokens
        val recoveredResults = (1..2).map { provider.getEligibleTokens() }

        assertThat(recoveredResults.last()).isEqualTo(recoveredTokens)
        assertThat(lookupCount.get()).isEqualTo(3)
    }

    @Test
    fun `getEligibleTokens does not cache an empty result`() {
        val warmedTokens = tokens("p_1")
        var snapshot = setOf<Token<TokenType.PRODUCT>>()
        every { bestSellersProductsDataProvider.get() } answers { snapshot }
        stubLookup { batch -> batch.associateWith { product(it) } }

        assertThat(provider.getEligibleTokens()).isEmpty()

        clock.advance(Duration.ofMinutes(2))
        snapshot = warmedTokens

        assertThat(provider.getEligibleTokens()).isEqualTo(warmedTokens)
    }

    private fun stubLookup(
        lookup: (Collection<Token<TokenType.PRODUCT>>) -> Map<Token<TokenType.PRODUCT>, ProductsCache.LocalizedProduct>,
    ) {
        every { productsCache.getProductsByTokens(any<Collection<Token<TokenType.PRODUCT>>>()) } answers {
            lookupCount.incrementAndGet()
            lookup(firstArg())
        }
    }

    private fun tokens(vararg ids: String): Set<Token<TokenType.PRODUCT>> =
        ids.toList().mapToSet { it.toToken<TokenType.PRODUCT>() }

    private fun product(
        token: Token<TokenType.PRODUCT>,
        saleState: Product.State = Product.State.FOR_SALE,
    ): ProductsCache.LocalizedProduct {
        return ProductsCache.LocalizedProduct(
            brandToken = "b_test".toToken<TokenType.BRAND>(),
            token = token,
            name = "product",
            description = null,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = saleState,
            preorderable = false,
            bestImage = null,
            images = listOf(),
            taxonomyType = null,
            options = setOf(),
        )
    }

    /**
     * Keeps entries in memory under the test clock, like the real cache, while loading them through
     * [FakeCaffeineProvider] so every loaded value must survive the production serialization round-trip.
     */
    private class TickingSerdeCaffeineProvider(private val clock: TestClock) : CaffeineProvider {
        private val serdeProvider = FakeCaffeineProvider(
            GsonBuilder().registerTypeHierarchyAdapter(TokenType::class.java, TokenTypeAdapter()).create(),
        )

        override fun <K : Any, V : Any> getWithRedisCaching(
            expireAfter: Duration,
            cacheName: String,
            keyTypeLiteral: TypeLiteral<K>,
            valueTypeLiteral: TypeLiteral<V>,
            batchLoadFunction: (Set<K>) -> Map<K, V>,
            maximumSize: Long,
            configOverride: CaffeineConfigOverride<K, V>,
            shouldNotCoordinateAcrossRegions: Boolean,
            serializerPerformanceMode: CacheSerializationPerformance,
            productArea: ProductArea,
        ): LoadingCache<K, V> {
            val roundTrippingCache = serdeProvider.getWithRedisCaching(
                expireAfter = expireAfter,
                cacheName = cacheName,
                keyTypeLiteral = keyTypeLiteral,
                valueTypeLiteral = valueTypeLiteral,
                batchLoadFunction = batchLoadFunction,
                maximumSize = maximumSize,
                configOverride = configOverride,
                shouldNotCoordinateAcrossRegions = shouldNotCoordinateAcrossRegions,
                serializerPerformanceMode = serializerPerformanceMode,
                productArea = productArea,
            )
            return Caffeine.newBuilder()
                .ticker { clock.nanoTime() }
                .executor(Runnable::run)
                .expireAfterWrite(expireAfter)
                .apply { configOverride.refreshAfter?.let { refreshAfterWrite(it) } }
                .maximumSize(maximumSize)
                .build { key -> roundTrippingCache.get(key) }
        }
    }
}
