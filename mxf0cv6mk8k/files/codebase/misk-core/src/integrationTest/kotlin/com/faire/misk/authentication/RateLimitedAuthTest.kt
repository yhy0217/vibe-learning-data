package com.faire.misk.authentication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RedisRateLimiterModule
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Test class for validating the behavior of the SecureMiskCallerAuthenticator.
 *
 * This test class focuses on:
 * - Ensuring that failed authentication attempts trigger the rate limiter.
 * - Verifying that successful authentication attempts are not rate-limited.
 * - Resetting the rate limiter after a specified time period.
 *
 * Note: Please verify at the end of each new test case that the rate limiter has been reset.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BOT_DEFENSE)
internal class RateLimitedAuthTest {
    @MiskTestModule
    private val module = RateLimitingAuthTestModule()

    @Inject
    lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    lateinit var mockAuthenticator: MockRateLimitedAuthenticator

    @Inject
    lateinit var clock: TestClock

    /**
     * The MockSecureMiskCallerAuthenticator uses the following rateLimiter configuration:
     * [RateLimitConfiguration.TEST_SECURE_MISK_CALLER_AUTHENTICATOR]
     */
    @Test
    fun `fail authentication attempts trigger rate limiter and is properly reset`() {
        // Force subsequent authentication attempts to fail.
        mockAuthenticator.setShouldAuthenticate(false)

        // Prove current caller is not blacklisted.
        assertThat(mockAuthenticator.isFailedRatelimited()).isFalse()

        // 2 Failed attempts trigger rate limiter.
        assertThat(
            endpointInvoker.invoke(
                AUTH_SERVICE_PATH,
            ).code,
        ).isEqualTo(403)

        // Verify current rate limiter has not triggered.
        assertThat(mockAuthenticator.isFailedRatelimited()).isFalse()
        assertThat(
            endpointInvoker.invoke(
                AUTH_SERVICE_PATH,
            ).code,
        ).isEqualTo(403)

        // Verify current rate limiter has triggered as two failed authentication attempts have been made.
        assertThat(mockAuthenticator.isFailedRatelimited()).isTrue()

        // Vaidate authentication is blocked.
        mockAuthenticator.setShouldAuthenticate(true)
        assertThat(
            endpointInvoker.invoke(
                AUTH_SERVICE_PATH,
            ).code,
        ).isEqualTo(403)

        // Allow subsequent authentication attempts to pass.
        mockAuthenticator.setShouldAuthenticate(true)

        // Reset Rate Limiter - With Time Buffer.
        clock.advance(10, TimeUnit.MILLISECONDS)

        // Verify rate limiter has been reset, and authentication is allowed.
        assertThat(mockAuthenticator.isFailedRatelimited()).isFalse()
        assertThat(
            endpointInvoker.invoke(
                AUTH_SERVICE_PATH,
            ).code,
        ).isEqualTo(200)
    }

    @Test
    fun `Fail Authentication if rateLimitKey is not present`() {
        // Force subsequent authentication attempts to fail.
        mockAuthenticator.setShouldAuthenticate(true)

        // Prove current authenticator is not in a blacklisted state.
        assertThat(mockAuthenticator.isFailedRatelimited()).isFalse()

        val defaultRateLimitKey = mockAuthenticator.rateLimitKey

        // Pass a valid rate limit key.
        assertThat(
            endpointInvoker.invoke(
                AUTH_SERVICE_PATH,
            ).code,
        ).isEqualTo(200)

        // Set invalid rate limit key.
        mockAuthenticator.rateLimitKey = ""

        // Invoke the endpoint with an invalid rate limit key.
        assertThat(
            endpointInvoker.invoke(
                AUTH_SERVICE_PATH,
            ).code,
        ).isEqualTo(403)

        // Reset Authenticator to default state.
        mockAuthenticator.rateLimitKey = defaultRateLimitKey
        mockAuthenticator.setShouldAuthenticate(true)
    }

    @Test
    fun `Sanity Test - No Rate Limiting`() {
        mockAuthenticator.setShouldAuthenticate(true)
        assertThat(
            endpointInvoker.invoke(
                AUTH_SERVICE_PATH,
            ).code,
        ).isEqualTo(200)
    }

    class RateLimitingAuthTestModule : KAbstractModule() {

        override fun configure() {
            // Note: This must be binded first to ensure the correct authenticator is used.
            multibind<MiskCallerAuthenticator>().to<MockRateLimitedAuthenticator>()
            multibind<AccessAnnotationEntry>().toInstance(
                AccessAnnotationEntry<SecureTestAccess>(
                    services = listOf(MockRateLimitedAuthenticator.SECURE_TEST_VERIFIED_SERVICE),
                ),
            )

            install(RedisRateLimiterModule)
            install(TestMiskCoreModule())
            install(WebActionModule.create<SecureAuthTestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.BOT_DEFENSE)
        class SecureAuthTestAction @Inject constructor() : WebAction {
            @Get(AUTH_SERVICE_PATH)
            @SecureTestAccess
            fun test(): String = "authenticated"
        }

        @Retention(AnnotationRetention.RUNTIME)
        @Target(AnnotationTarget.FUNCTION)
        annotation class SecureTestAccess

        // Required for the RateLimiting Module.
        @Provides
        @Named("approximateNumberOfKubernetesNodes")
        internal fun provideApproximateNumberOfKubernetesNodes(): Long = 25
    }
}

private const val AUTH_SERVICE_PATH = "/auth/test-external-service"
