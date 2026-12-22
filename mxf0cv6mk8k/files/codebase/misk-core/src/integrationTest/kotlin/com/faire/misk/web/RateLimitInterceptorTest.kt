package com.faire.misk.web

import com.faire.api.ApiException
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.ratelimit.RateLimit
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.TestRateLimiterModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class RateLimitInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `rate limits are respected`() {
        // The first time should succeed
        assertThat(endpointInvoker.invoke(PATH_DEFAULT_DEADLINE).code).isEqualTo(200)
        // The second time should fail because we didn't advance the clock
        assertThat(endpointInvoker.invoke(PATH_DEFAULT_DEADLINE).code).isEqualTo(429)

        // Third should work after advancing the clock to a new window
        clock.advance(2, TimeUnit.MINUTES)
        assertThat(endpointInvoker.invoke(PATH_DEFAULT_DEADLINE).code).isEqualTo(200)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(TestJobPublisherModule())
            install(TestRateLimiterModule())
            install(WebActionModule.create<TestAction>())
            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
            multibind<NetworkInterceptor.Factory>().to<RateLimitInterceptor.Factory>()
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(PATH_DEFAULT_DEADLINE)
            @Unauthenticated
            @RateLimit(
                allowedCount = 1,
                time = 1,
                timeUnit = TimeUnit.MINUTES,
                RateLimitConfiguration.RateLimiterType.POD_IN_MEMORY,
            )
            fun oncePerMinute(): String {
                return "once-per-minute"
            }
        }
    }
}

private const val PATH_DEFAULT_DEADLINE = "/default-deadline"
