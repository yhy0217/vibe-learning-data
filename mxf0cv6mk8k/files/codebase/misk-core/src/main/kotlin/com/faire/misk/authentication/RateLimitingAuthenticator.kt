package com.faire.misk.authentication

import com.faire.misk.authentication.AuthenticatorSettings.ENABLE_AUTHENTICATOR_RATE_LIMITING
import com.faire.ratelimit.RateLimiter
import com.faire.settings.Settings
import misk.MiskCaller
import misk.security.authz.MiskCallerAuthenticator

/**
 * Abstract base class that enforces rate limiting and logging for all authentication attempts.
 *
 * ## Who should use this?
 * - **Any Authenticator that is external facing.**
 *
 * ## Features:
 * - **Rate Limiting**: Applies per-identifier rate limits on authentication failure attempts.
 */
abstract class RateLimitingAuthenticator(
    private val settings: Settings,
    private val rateLimiterList: List<RateLimiter>,
) : MiskCallerAuthenticator {

    private fun incrementRateLimitCounters(identifier: String) {
        for (rateLimiter in rateLimiterList) {
            rateLimiter.tryAcquire(identifier)
        }
    }

    /**
     * Returns a unique identifier used for rate limiting failed authentication attempts.
     *
     * Note: This identifier should be unique to the caller and should not be easily guessable.
     *
     * Common examples include:
     * - IP address
     * - Service name
     * - Hashed API key
     * - User email (SSO)
     *
     * @return A unique identifier for the caller, or `null` which will result in failed authentication.
     */
    abstract fun rateLimitKey(): String?

    /**
     * Defines the core authentication logic.
     *
     * @return A valid [MiskCaller] if authentication succeeds, otherwise `null`.
     */
    abstract fun performAuthentication(): MiskCaller?

    /**
     * Main entry point for authentication.
     *
     * Applies rate limiting based on the identifier provided by [rateLimitKey], and only
     * proceeds with authentication if allowed.
     *
     * On authentication failure, the identifier's rate limiter counters are incremented.
     *
     * @return A [MiskCaller] if authentication is successful, otherwise `null`.
     */
    final override fun getAuthenticatedCaller(): MiskCaller? {
        val identifier = rateLimitKey()

        // If no identifier is available fail authentication.
        if (identifier.isNullOrBlank()) {
            return null
        }

        // Enforce rate limits.
        for (rateLimiter in rateLimiterList) {
            if (!rateLimiter.checkAllowed(identifier)) {
                if (settings.get(ENABLE_AUTHENTICATOR_RATE_LIMITING)) {
                    incrementRateLimitCounters(identifier)
                    return null
                }
            }
        }

        // Attempt authentication and update rate limits on failure.
        val caller = performAuthentication()
        if (caller == null) {
            incrementRateLimitCounters(identifier)
        }

        return caller
    }

    /**
     * Checks if the given identifier is rate-limited based on failed authentication attempts.
     *
     * @param rateLimitKey The caller identifier to check.
     * @return True if the identifier is actively blocked by rate-limiters, false otherwise.
     */
    protected fun hasExceededRatelimit(rateLimitKey: String): Boolean {
        for (rateLimiter in rateLimiterList) {
            if (!rateLimiter.checkAllowed(rateLimitKey)) {
                return true
            }
        }
        return false
    }
}
