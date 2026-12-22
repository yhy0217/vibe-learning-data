package com.faire.shop_integration.faire.brand.admin

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.ratelimit.RateLimitConfiguration.RateLimiterType.GLOBAL_REDIS
import com.faire.ratelimit.RateLimitConfiguration.StagingOrPrereleaseRateLimitPolicy.NO_EXTRA_CREDITS
import com.faire.ratelimit.RateLimitConfigurationData
import com.faire.ratelimit.RateLimiterFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit

/**
 * A frame renews on demand roughly once every 50 seconds, so the per-session ceiling is a small multiple of the
 * expected rate. A start has no prior token whose `sid` could be trusted, so it is capped per acting operator instead.
 */
private val TOKEN_PER_SESSION_RATE_LIMIT = RateLimitConfigurationData(
    name = "SHOPIFY_IMPERSONATE_TOKEN_PER_SESSION",
    allowedCount = 10L,
    time = 1,
    timeUnit = TimeUnit.MINUTES,
    type = GLOBAL_REDIS,
    stagingOrPrereleasePolicy = NO_EXTRA_CREDITS,
)

private val SESSION_START_PER_ACTOR_RATE_LIMIT = RateLimitConfigurationData(
    name = "SHOPIFY_IMPERSONATE_SESSION_START_PER_ACTOR",
    allowedCount = 30L,
    time = 1,
    timeUnit = TimeUnit.HOURS,
    type = GLOBAL_REDIS,
    stagingOrPrereleasePolicy = NO_EXTRA_CREDITS,
)

internal interface ShopifyImpersonateTokenRateLimiter {
    fun tryAcquireForSession(sid: String): Boolean

    fun tryAcquireForSessionStart(actorToken: Token<USER>): Boolean
}

@Singleton
internal class RealShopifyImpersonateTokenRateLimiter @Inject constructor(
    private val rateLimiterFactory: RateLimiterFactory,
) : ShopifyImpersonateTokenRateLimiter {
    override fun tryAcquireForSession(sid: String): Boolean {
        return rateLimiterFactory.get(TOKEN_PER_SESSION_RATE_LIMIT).tryAcquire(sid)
    }

    override fun tryAcquireForSessionStart(actorToken: Token<USER>): Boolean {
        return rateLimiterFactory.get(SESSION_START_PER_ACTOR_RATE_LIMIT).tryAcquire(actorToken)
    }
}
