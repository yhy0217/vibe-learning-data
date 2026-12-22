package com.faire.misk.authentication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.UserSession
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.authentication.metrics.SessionServiceAllowlistShadowDeniedMetric
import com.faire.misk.authentication.metrics.SessionServiceAllowlistShadowDeniedMetric.Labels
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.AUTH)
internal class SessionServiceAllowlistShadowInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `allowlisted service is not counted`() {
        assertThat(endpointInvoker.invoke(BACKEND_ONLY_PATH, service = BACKEND_SERVICE).code).isEqualTo(200)

        assertThatShadowDenied(BACKEND_ONLY_PATH, BACKEND_SERVICE).recordedNoMetrics()
    }

    @Test
    fun `other service is allowed and counted`() {
        assertThat(endpointInvoker.invoke(BACKEND_ONLY_PATH, service = OTHER_SERVICE).code).isEqualTo(200)

        assertThatShadowDenied(BACKEND_ONLY_PATH, OTHER_SERVICE).recordedAtLeastOneMetric()
    }

    @Test
    fun `ingress call is allowed and counted`() {
        assertThat(endpointInvoker.invoke(BACKEND_ONLY_PATH).code).isEqualTo(200)

        assertThatShadowDenied(BACKEND_ONLY_PATH, INGRESS_SERVICE).recordedAtLeastOneMetric()
    }

    @Test
    fun `session-only action is not counted`() {
        assertThat(endpointInvoker.invoke(SESSION_ONLY_PATH, service = OTHER_SERVICE).code).isEqualTo(200)

        assertThatShadowDenied(SESSION_ONLY_PATH, OTHER_SERVICE).recordedNoMetrics()
    }

    private fun assertThatShadowDenied(path: String, caller: String) =
        assertThatMetric(SessionServiceAllowlistShadowDeniedMetric)
            .withLabels(
                Labels.API withValue path,
                Labels.CALLER withValue caller,
            )
            .withLabelsFrom(ProductArea.TEST)

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(BACKEND_ONLY_PATH)
            @BackendAccess
            @UserSession(allowPublic = true)
            fun backendOnly(): String = "backend only"

            @Get(SESSION_ONLY_PATH)
            @UserSession(allowPublic = true)
            fun sessionOnly(): String = "session only"
        }
    }
}

private const val BACKEND_ONLY_PATH = "/backend-only"
private const val SESSION_ONLY_PATH = "/session-only"
private const val BACKEND_SERVICE = "backend"
private const val OTHER_SERVICE = "search"
private const val INGRESS_SERVICE = "_ingress"
