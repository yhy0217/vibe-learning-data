package com.faire.misk.authentication

import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimiterFactory
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller

/**
 * A mock implementation of [RateLimitingAuthenticator] for testing purposes.
 */
@Singleton
class MockRateLimitedAuthenticator @Inject internal constructor(
    internal val settings: Settings,
    rateLimiterFactory: RateLimiterFactory,
) : RateLimitingAuthenticator(
    settings = settings,
    rateLimiterList = listOf(
        rateLimiterFactory.get(RateLimitConfiguration.TEST_SECURE_MISK_CALLER_AUTHENTICATOR),
    ),
) {
    private var shouldAuthenticate: Boolean = true

    var rateLimitKey = "test-identifier"
    override fun rateLimitKey(): String {
        return rateLimitKey
    }

    /**
     * Authenticates the caller based on the shouldAuthenticate flag, to mimic real-world failed or successful
     * authentication.
     *
     * @return A MiskCaller if authentication is successful, null otherwise.
     */
    override fun performAuthentication(): MiskCaller? {
        return if (shouldAuthenticate) {
            MiskCaller(
                service = SECURE_TEST_VERIFIED_SERVICE,
            )
        } else {
            null
        }
    }

    fun setShouldAuthenticate(value: Boolean) {
        shouldAuthenticate = value
    }

    /**
     * Checks if the caller is rate-limited based on failed authentication attempts, used to prove
     * that the rate limiter is working as expected.
     */
    fun isFailedRatelimited(identifier: String = rateLimitKey()): Boolean {
        return super.hasExceededRatelimit(identifier)
    }

    companion object {
        const val SECURE_TEST_VERIFIED_SERVICE = "secure-test-verified-service"
    }
}
