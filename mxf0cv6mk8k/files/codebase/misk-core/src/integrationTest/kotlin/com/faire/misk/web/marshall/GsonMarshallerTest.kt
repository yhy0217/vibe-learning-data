package com.faire.misk.web.marshall

import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.marshall.metrics.GsonMarshallerResponseBodySerializationMetric
import com.faire.misk.web.marshall.metrics.GsonMarshallerResponseBodySerializationMetric.Labels.PATH_PATTERN
import com.faire.proto.data.User
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class GsonMarshallerTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `metrics are properly recorded`() {
        endpointInvoker.invoke(PATH)

        assertThatMetric(GsonMarshallerResponseBodySerializationMetric)
            .withLabels(
                PATH_PATTERN withValue PATH,
            )
            .recordedAtLeastOneMetric()
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(GsonMarshallerModule)
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
            bind<ServiceName>().toInstance(ServiceName(SERVICE_NAME))
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            fun recordMetricsEndpoint(): User {
                return User()
            }
        }
    }
}

private const val SERVICE_NAME = "test-service"
private const val PATH = "/path"
