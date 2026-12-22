package com.faire.misk.tracing

import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.awaitMetricAssertion
import com.faire.core.observability.metrics.toMetricLabels
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestServiceClient
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.webserver.Apdex
import com.faire.webserver.metrics.FaireServletRequestHitMetric
import com.faire.webserver.metrics.FaireServletRequestHitMetric.Labels
import com.faire.webserver.metrics.FaireServletRequestMetric
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ERROR_PATH = "/api/error"

@TagProductArea(ProductArea.WEBSERVER)
@MiskTest(startService = true)
internal class HttpMetricsInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @BeforeEach
    fun setup() {
        tracer.reset()
    }

    @Test
    fun `intercept - given a valid endpoint call throwing an exception, should intercept and trace with error as expected`() {
        val response = endpointInvoker.invoke(ERROR_PATH)

        assertThat(response.code).isEqualTo(500)

        awaitMetricAssertion {
            assertThatMetric(FaireServletRequestHitMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$ERROR_PATH",
                    Labels.PRIORITY withValue Priority.NORMAL,
                    Labels.LOCALE_NAME withValue "unknown",
                    Labels.ERROR withValue true,
                    Labels.HTTP_STATUS_CODE withValue 500,
                    Labels.IS_DARK_READ withValue false,
                    *ProductArea.TEST.toMetricLabels(),
                )
                .hasCountOf(1)

            assertThatMetric(FaireServletRequestMetric)
                .withLabels(
                    FaireServletRequestMetric.Labels.LATENCY_MONITORED withValue false,
                    FaireServletRequestMetric.Labels.RESOURCE_NAME withValue "get_$ERROR_PATH",
                    FaireServletRequestMetric.Labels.PRIORITY withValue Priority.NORMAL,
                    *ProductArea.TEST.toMetricLabels(),
                )
                .hasSumValueOf(0)
        }
    }

    @Test
    fun `intercept - given a valid grpc call, should intercept and trace as expected`() {
        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)
        val expectedResponse = GetGrpcTestResponse(123L, "name", true)

        val call = client.GetGrpcTest()
        val grpcPath = call.method.path

        val response = call.executeBlocking(request)
        assertThat(response).isEqualTo(expectedResponse)

        awaitMetricAssertion {
            assertThatMetric(FaireServletRequestHitMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "post_$grpcPath",
                    Labels.PRIORITY withValue Priority.EXTRA_LOW,
                    Labels.LOCALE_NAME withValue "unknown",
                    Labels.ERROR withValue false,
                    Labels.HTTP_STATUS_CODE withValue 200,
                    Labels.IS_DARK_READ withValue false,
                    *ProductArea.TEST.toMetricLabels(),
                )
                .hasCountOf(1)

            assertThatMetric(FaireServletRequestMetric)
                .withLabels(
                    FaireServletRequestMetric.Labels.LATENCY_MONITORED withValue false,
                    FaireServletRequestMetric.Labels.RESOURCE_NAME withValue "post_$grpcPath",
                    FaireServletRequestMetric.Labels.PRIORITY withValue Priority.EXTRA_LOW,
                    *ProductArea.TEST.toMetricLabels(),
                )
                .hasSumValueOf(1.2)
        }
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            bind<ServiceName>().toInstance(ServiceName("fake-service"))

            multibind<NetworkInterceptor.Factory>().to<HttpMetricsInterceptor.Factory>()

            install(WebActionModule.create<TestRestAction>())
            install(WebActionModule.create<TestGrpcAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestRestAction @Inject constructor() : WebAction {
            @Get(ERROR_PATH)
            @Unauthenticated
            fun error(): String = throw Exception("error")
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestGrpcAction @Inject constructor(
            private val clock: TestClock,
        ) : WebAction, TestServiceGetGrpcTestBlockingServer {
            @Apdex(800)
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse {
                clock.advance(1200)

                return GetGrpcTestResponse(
                    id = request.id,
                    name = request.name,
                    active = request.active,
                )
            }
        }
    }
}
