package com.faire.misk.ratelimit

import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimitConfiguration.StagingOrPrereleaseRateLimitPolicy.NO_EXTRA_CREDITS
import java.util.concurrent.TimeUnit

/**
 * Used to annotate a web action to be rate limited by IP address.
 */
// TODO(jeff) - Consolidate this with the annotation in core-ratelimiter-api
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class RateLimit(
    val allowedCount: Long,
    val time: Int,
    val timeUnit: TimeUnit,
    val type: RateLimitConfiguration.RateLimiterType,
    val stagingOrPrereleasePolicy: RateLimitConfiguration.StagingOrPrereleaseRateLimitPolicy = NO_EXTRA_CREDITS,
)
