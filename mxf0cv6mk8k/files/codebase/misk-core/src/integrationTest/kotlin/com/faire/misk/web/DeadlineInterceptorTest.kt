package com.faire.misk.web

import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.deadline.DeadlineProvider
import com.faire.deadline.DeadlineProvider.Companion.TIMEOUT_OVERRIDE_HEADER_NAME
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.QueryParam
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class DeadlineInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `default deadline`() {
        assertThat(endpointInvoker.invoke(PATH_DEFAULT_DEADLINE).body.string()).isEqualTo(PATH_DEFAULT_DEADLINE)
    }

    @Test
    fun `custom deadline`() {
        assertThat(endpointInvoker.invoke(PATH_CUSTOM_DEADLINE).body.string()).isEqualTo(PATH_CUSTOM_DEADLINE)
    }

    @Test
    fun `override deadline allowed`() {
        assertThat(
            endpointInvoker.invoke(
                PATH_CUSTOM_DEADLINE,
                queries = mapOf("checkTimeoutInSeconds" to "1"),
                headers = httpHeadersOf(TIMEOUT_OVERRIDE_HEADER_NAME to "1S"),
            ).body.string(),
        ).isEqualTo(PATH_CUSTOM_DEADLINE)
        // Even when deadline can be overridden, callers cannot extend it beyond deadline specified by the endpoint.
        assertThat(
            endpointInvoker.invoke(
                PATH_CUSTOM_DEADLINE,
                queries = mapOf("checkTimeoutInSeconds" to "5"),
                headers = httpHeadersOf(TIMEOUT_OVERRIDE_HEADER_NAME to "1M"),
            ).body.string(),
        ).isEqualTo(PATH_CUSTOM_DEADLINE)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
            multibind<NetworkInterceptor.Factory>().to<DeadlineInterceptor.Factory>()
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor(
            private val clock: Clock,
            private val deadlineProvider: DeadlineProvider,
            private val configVars: ConfigVars,
        ) : WebAction {
            @Get(PATH_DEFAULT_DEADLINE)
            @Unauthenticated
            fun defaultDeadline(): String {
                assertThat(deadlineProvider.get()).isEqualTo(
                    clock.currentInstant().plus(
                        Duration.ofMillis(configVars.getLong(CoreConfigKey.DEFAULT_REQUEST_DEADLINE_MILLIS)),
                    ),
                )
                return PATH_DEFAULT_DEADLINE
            }

            @Get(PATH_CUSTOM_DEADLINE)
            @Unauthenticated
            @Deadline(5, TimeUnit.SECONDS)
            fun customDeadline(
                @QueryParam("checkTimeoutInSeconds") checkTimeoutInSeconds: String?,
            ): String {
                val timeout = if (!checkTimeoutInSeconds.isNullOrBlank()) checkTimeoutInSeconds.toLong() else 5
                assertThat(deadlineProvider.get()).isEqualTo(clock.currentInstant().plusSeconds(timeout))
                return PATH_CUSTOM_DEADLINE
            }
        }
    }
}

private const val PATH_DEFAULT_DEADLINE = "/default-deadline"
private const val PATH_CUSTOM_DEADLINE = "/custom-deadline"
