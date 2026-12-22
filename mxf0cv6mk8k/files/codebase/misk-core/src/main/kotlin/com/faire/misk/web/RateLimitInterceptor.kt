package com.faire.misk.web

import com.faire.api.ApiException
import com.faire.misk.ratelimit.RateLimit
import com.faire.ratelimit.IRateLimitConfiguration
import com.faire.ratelimit.IpAddressBasedRateLimiterFactory
import com.faire.ratelimit.IpBasedRateLimiter
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimitConfiguration.StagingOrPrereleaseRateLimitPolicy
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import java.util.concurrent.TimeUnit
import kotlin.reflect.full.findAnnotation

internal class RateLimitInterceptor private constructor(
    private val ipBasedRateLimiter: IpBasedRateLimiter,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        if (ipBasedRateLimiter.tryAcquire()) {
            chain.proceed(chain.httpCall)
        } else {
            throw ApiException.tooManyRequests()
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val ipAddressBasedRateLimiterFactory: IpAddressBasedRateLimiterFactory,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): RateLimitInterceptor? {
            val rateLimit = action.function.findAnnotation<RateLimit>() ?: return null
            val rateLimitConfiguration = object : IRateLimitConfiguration {
                override val name: String = action.name
                override val allowedCount: Long = rateLimit.allowedCount
                override val allowedSecondaryIdentifierCount: Long? = null
                override val time: Int = rateLimit.time
                override val timeUnit: TimeUnit = rateLimit.timeUnit
                override val stagingOrPrereleasePolicy: StagingOrPrereleaseRateLimitPolicy = rateLimit.stagingOrPrereleasePolicy
                override val type: RateLimitConfiguration.RateLimiterType = rateLimit.type
                override val newType: RateLimitConfiguration.RateLimiterType? = null
                override val weightingStrategy: RateLimitConfiguration.WeightingStrategy? = null
                override val bucketSize: Int? = null
            }

            return RateLimitInterceptor(
                ipAddressBasedRateLimiterFactory.get(rateLimitConfiguration),
            )
        }
    }
}
