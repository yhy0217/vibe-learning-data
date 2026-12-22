package com.faire.layout.recommendations.landing

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.ConfigVars
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.dataseeder.DataSeeding
import com.faire.e2e.EndToEndTesting
import com.faire.layout.RecommendationsLandingPageSetting.RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_ALLOWED_HITS
import com.faire.layout.RecommendationsLandingPageSetting.RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_TIME_WINDOW_MILLIS
import com.faire.layout.recommendations.landing.metrics.RecommendationsLandingPageRateLimitRejectionMetric
import com.faire.layout.recommendations.landing.metrics.RecommendationsLandingPageRateLimitRejectionMetric.Labels.RECOMMENDATION_TYPE
import com.faire.persistence.redis.AsyncRedisClient
import com.faire.proto.data.RecommendationsLandingPageType
import com.faire.ratelimit.ConfigurableRedisRateLimiter
import com.faire.ratelimit.ForRateLimiting
import com.faire.ratelimit.RateLimiterConfigKey
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
private val slowLogger = SlowLogger(logger)

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RecommendationsLandingPageRateLimiter @Inject internal constructor(
    private val settings: Settings,
    private val dataSeeding: DataSeeding,
    private val endToEndTesting: EndToEndTesting,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    asyncRedisClient: AsyncRedisClient,
    clock: Clock,
    @ForRateLimiting executorService: ExecutorService,
    configVars: ConfigVars,
) {
    private val redisRateLimiter = ConfigurableRedisRateLimiter(
        cacheName = "recommendationsLandingPage_rateLimiter",
        asyncRedisClient = asyncRedisClient,
        executorService = executorService,
        clock = clock,
        readTimeoutMs = configVars.getLong(RateLimiterConfigKey.RATE_LIMITER_REDIS_READ_TIMEOUT_MS),
    )

    fun rateLimitRequests(retailerToken: Token<RETAILER>, type: RecommendationsLandingPageType) {
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        if (requestInformation?.isPerfDarkReads == true) return
        if (endToEndTesting.isAuthenticated(requestInformation?.getHeader(EndToEndTesting.E2E_AUTH_HEADER))) return
        if (dataSeeding.isAuthenticated(requestInformation?.getHeader(DataSeeding.DATA_SEEDER_AUTH_HEADER))) return

        val isAllowed = redisRateLimiter.isAllowed(
            primaryIdentifier = retailerToken.id,
            checkLimitReachedOnly = false,
            windowMillis = settings.get(RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_TIME_WINDOW_MILLIS),
            countWithCredits = settings.get(RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_ALLOWED_HITS),
        )
        if (!isAllowed) {
            RecommendationsLandingPageRateLimitRejectionMetric.increment(RECOMMENDATION_TYPE withValue type)
            slowLogger.warn(
                key = "recommendations-landing-page-rate-limited",
                messageSupplier = { "Rejected recommendations landing page request over the per-retailer rate limit" },
            ) {
                mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) +
                    CustomLogDetails.metadata("recommendationType" to type.name)
            }
            throw ApiException.tooManyRequests("Too many recommendations landing page requests from retailer ${retailerToken.id}.")
        }
    }
}
