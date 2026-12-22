package com.faire.layout.recommendations.landing

import com.faire.api.isTooManyRequests
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.ConfigVars
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClock
import com.faire.dataseeder.DataSeeding
import com.faire.e2e.EndToEndTesting
import com.faire.layout.RecommendationsLandingPageSetting
import com.faire.layout.RecommendationsLandingPageSetting.RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_ALLOWED_HITS
import com.faire.layout.RecommendationsLandingPageSetting.RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_TIME_WINDOW_MILLIS
import com.faire.layout.recommendations.landing.metrics.RecommendationsLandingPageRateLimitRejectionMetric
import com.faire.layout.recommendations.landing.metrics.RecommendationsLandingPageRateLimitRejectionMetric.Labels.RECOMMENDATION_TYPE
import com.faire.persistence.redis.AsyncRedisClient
import com.faire.persistence.redis.key.RedisKey
import com.faire.proto.data.RecommendationsLandingPageType.RECENTLY_VIEWED_PRODUCTS
import com.faire.ratelimit.RateLimiterConfigKey
import com.faire.ratelimit.RedisRateLimiterWindowKey
import com.faire.settings.FakeSettings
import com.google.common.util.concurrent.MoreExecutors
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.concurrent.CompletableFuture

private const val ALLOWED_HITS = 3L
private const val WINDOW_MILLIS = 60_000L

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RecommendationsLandingPageRateLimiterTest {
    private val settings = FakeSettings.create(definitions = setOf(RecommendationsLandingPageSetting))
    private val dataSeeding = mockk<DataSeeding>()
    private val endToEndTesting = mockk<EndToEndTesting>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val asyncRedisClient = mockk<AsyncRedisClient>()
    private val configVars = mockk<ConfigVars>()
    private val clock = TestClock()

    private val hitsByKey = mutableMapOf<RedisKey, Int>()

    private val retailerToken = Token.generate<RETAILER>()

    private lateinit var rateLimiter: RecommendationsLandingPageRateLimiter

    @BeforeEach
    fun setUp() {
        settings.writeSingleValue(RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_ALLOWED_HITS, ALLOWED_HITS)
        settings.writeSingleValue(RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_TIME_WINDOW_MILLIS, WINDOW_MILLIS)
        every { dataSeeding.isAuthenticated(any()) } returns false
        every { endToEndTesting.isAuthenticated(any()) } returns false
        every { requestInformationProvider.getIfInScope() } returns null
        every { configVars.getLong(RateLimiterConfigKey.RATE_LIMITER_REDIS_READ_TIMEOUT_MS) } returns 50L
        every { asyncRedisClient.mgetBytes(any()) } answers {
            CompletableFuture.completedFuture(
                firstArg<List<RedisKey>>().map { key -> hitsByKey[key]?.toString()?.toByteArray() },
            )
        }
        every { asyncRedisClient.increment(any()) } answers {
            val hits = hitsByKey.merge(firstArg(), 1, Int::plus)
            CompletableFuture.completedFuture(requireNotNull(hits).toLong())
        }
        every { asyncRedisClient.pexpire(any<RedisKey>(), any()) } returns CompletableFuture.completedFuture(true)

        rateLimiter = RecommendationsLandingPageRateLimiter(
            settings = settings,
            dataSeeding = dataSeeding,
            endToEndTesting = endToEndTesting,
            actionScopedRequestInformation = requestInformationProvider,
            asyncRedisClient = asyncRedisClient,
            clock = clock,
            executorService = MoreExecutors.newDirectExecutorService(),
            configVars = configVars,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `allows requests under the limit and counts them against the retailer's window`() {
        repeat(ALLOWED_HITS.toInt()) {
            assertThatCode { rateLimiter.rateLimitRequests(retailerToken, RECENTLY_VIEWED_PRODUCTS) }.doesNotThrowAnyException()
        }

        assertThat(hitsByKey).containsExactly(entry(currentWindowKeyFor(retailerToken), ALLOWED_HITS.toInt()))
        assertThatMetric(RecommendationsLandingPageRateLimitRejectionMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `rejects the request that exceeds the limit with 429 and records the rejection`() {
        repeat(ALLOWED_HITS.toInt()) { rateLimiter.rateLimitRequests(retailerToken, RECENTLY_VIEWED_PRODUCTS) }

        assertThatThrownBy { rateLimiter.rateLimitRequests(retailerToken, RECENTLY_VIEWED_PRODUCTS) }
            .isTooManyRequests("Too many recommendations landing page requests from retailer ${retailerToken.id}.")
        assertThat(hitsByKey).containsExactly(entry(currentWindowKeyFor(retailerToken), ALLOWED_HITS.toInt()))
        assertThatMetric(RecommendationsLandingPageRateLimitRejectionMetric)
            .withLabels(RECOMMENDATION_TYPE withValue RECENTLY_VIEWED_PRODUCTS)
            .hasCountOf(1)
    }

    @Test
    fun `rate limit is enforced per retailer`() {
        val otherRetailerToken = Token.generate<RETAILER>()
        repeat(ALLOWED_HITS.toInt()) { rateLimiter.rateLimitRequests(retailerToken, RECENTLY_VIEWED_PRODUCTS) }

        assertThatCode { rateLimiter.rateLimitRequests(otherRetailerToken, RECENTLY_VIEWED_PRODUCTS) }.doesNotThrowAnyException()
        assertThat(hitsByKey).containsOnly(
            entry(currentWindowKeyFor(retailerToken), ALLOWED_HITS.toInt()),
            entry(currentWindowKeyFor(otherRetailerToken), 1),
        )
    }

    @Test
    fun `perf dark reads bypass the rate limit`() {
        hitsByKey[currentWindowKeyFor(retailerToken)] = ALLOWED_HITS.toInt()
        every { requestInformationProvider.getIfInScope() } returns mockk { every { isPerfDarkReads } returns true }

        assertThatCode { rateLimiter.rateLimitRequests(retailerToken, RECENTLY_VIEWED_PRODUCTS) }.doesNotThrowAnyException()
        assertThat(hitsByKey[currentWindowKeyFor(retailerToken)]).isEqualTo(ALLOWED_HITS.toInt())
    }

    @Test
    fun `end to end traffic bypasses the rate limit`() {
        hitsByKey[currentWindowKeyFor(retailerToken)] = ALLOWED_HITS.toInt()
        every { endToEndTesting.isAuthenticated(any()) } returns true

        assertThatCode { rateLimiter.rateLimitRequests(retailerToken, RECENTLY_VIEWED_PRODUCTS) }.doesNotThrowAnyException()
        assertThat(hitsByKey[currentWindowKeyFor(retailerToken)]).isEqualTo(ALLOWED_HITS.toInt())
    }

    @Test
    fun `data seeding traffic bypasses the rate limit`() {
        hitsByKey[currentWindowKeyFor(retailerToken)] = ALLOWED_HITS.toInt()
        every { dataSeeding.isAuthenticated(any()) } returns true

        assertThatCode { rateLimiter.rateLimitRequests(retailerToken, RECENTLY_VIEWED_PRODUCTS) }.doesNotThrowAnyException()
        assertThat(hitsByKey[currentWindowKeyFor(retailerToken)]).isEqualTo(ALLOWED_HITS.toInt())
    }

    private fun currentWindowKeyFor(token: Token<RETAILER>): RedisKey = RedisRateLimiterWindowKey(
        rateLimiterName = "recommendationsLandingPage_rateLimiter",
        identifier = token.id,
        window = clock.currentTimeMillis() / WINDOW_MILLIS,
    )
}
