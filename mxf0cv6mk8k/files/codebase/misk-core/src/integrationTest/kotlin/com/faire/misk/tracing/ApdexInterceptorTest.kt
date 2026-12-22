package com.faire.misk.tracing

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.awaitMetricAssertion
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestServiceClient
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import com.faire.misk.logging.RequestLoggingInterceptor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.webserver.Apdex
import com.faire.webserver.metrics.ApdexByRequestMetric
import com.faire.webserver.metrics.ApdexByRequestMetric.Labels
import com.faire.webserver.tracers.ApdexTracer
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.UnauthenticatedException
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility
import org.junit.jupiter.api.Test
import java.time.Duration

private const val PATH = "/call/apdex"
private const val OPTED_OUT_PATH = "/call/apdex/opted-out"
private const val DENIED_PATH = "/call/denied"
private const val HTTP_ACTION_OPERATION = "http.action"
private val SPAN_FINISH_TIMEOUT: Duration = Duration.ofSeconds(5)

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class ApdexInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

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
            assertThatMetric(ApdexByRequestMetric)
                .withLabelsFrom(ProductArea.TEST)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "post_$grpcPath",
                    Labels.PRIORITY withValue Priority.EXTRA_LOW,
                )
                .hasCountOf(1)
                .hasSumValueOf(1.0)

            val tags = getHttpActionSpan().tags()
            assertThat(tags).containsEntry(ApdexTracer.TAG_APDEX_SCORE, 1.0)
        }
    }

    @Test
    fun `intercept - given a valid endpoint call, should intercept and trace as expected`() {
        val response = endpointInvoker.invoke(PATH)
        assertThat(response.code).isEqualTo(200)

        awaitMetricAssertion {
            assertThatMetric(ApdexByRequestMetric)
                .withLabelsFrom(ProductArea.TEST)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$PATH",
                    Labels.PRIORITY withValue Priority.EXTRA_LOW,
                )
                .hasCountOf(1)
                .hasSumValueOf(1.0)

            val tags = getHttpActionSpan().tags()
            assertThat(tags).containsEntry(ApdexTracer.TAG_APDEX_SCORE, 1.0)
        }
    }

    @Test
    fun `intercept - a 401 should not be considered as error`() {
        val response = endpointInvoker.invoke(DENIED_PATH)
        assertThat(response.code).isEqualTo(401)

        awaitMetricAssertion {
            assertThatMetric(ApdexByRequestMetric)
                .withLabelsFrom(ProductArea.TEST)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$DENIED_PATH",
                    Labels.PRIORITY withValue Priority.EXTRA_LOW,
                )
                .hasCountOf(1)
                .hasSumValueOf(1.0)

            val tags = getHttpActionSpan().tags()
            assertThat(tags).containsEntry(ApdexTracer.TAG_APDEX_SCORE, 1.0)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `ApdexTracer#sendMetrics - given a call to the untracked endpoints, should not compute`() {
        val untrackedEndpoints = listOf("/_liveness", "/_readiness")

        for (endpoint in untrackedEndpoints) {
            val response = endpointInvoker.invoke(endpoint)
            assertThat(response.code).isEqualTo(200)

            assertThatMetric(ApdexByRequestMetric)
                .withAnyLabels()
                .recordedNoMetrics()

            val tags = getHttpActionSpan().tags()
            assertThat(tags).doesNotContainKey(ApdexTracer.TAG_APDEX_SCORE)

            // Reset the tracer before the next iteration
            tracer.reset()
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `ApdexTracer#sendMetrics - given a call to an opted out endpoint, should not compute`() {
        val response = endpointInvoker.invoke(OPTED_OUT_PATH)
        assertThat(response.code).isEqualTo(200)
        TestInfoAppender.busyPollLastEntry()

        assertThatMetric(ApdexByRequestMetric)
            .withAnyLabels()
            .recordedNoMetrics()

        val tags = getHttpActionSpan().tags()
        assertThat(tags).doesNotContainKey(ApdexTracer.TAG_APDEX_SCORE)
    }

    private fun getHttpActionSpan(): MockSpan {
        Awaitility.await()
            .atMost(SPAN_FINISH_TIMEOUT)
            .until { tracer.finishedSpans().any { it.operationName() == HTTP_ACTION_OPERATION } }
        return tracer.finishedSpans().single { it.operationName() == HTTP_ACTION_OPERATION }
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())

            multibind<NetworkInterceptor.Factory>().to<ApdexInterceptor.Factory>()
            // This is required to capture uncaught exceptions.
            multibind<NetworkInterceptor.Factory>().to<RequestLoggingInterceptor.Factory>()

            install(WebActionModule.create<TestRestAction>())
            install(WebActionModule.create<TestGrpcAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestRestAction @Inject constructor() : WebAction {
            @Get(PATH)
            @Apdex(800)
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            fun call(): String = "Hello, world"

            @Get(DENIED_PATH)
            @Apdex(800)
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            fun denied(): String = throw UnauthenticatedException()

            @Get(OPTED_OUT_PATH)
            @Apdex(optOut = true)
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            fun optedOut(): String = "No"
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestGrpcAction @Inject constructor() : WebAction, TestServiceGetGrpcTestBlockingServer {
            @Apdex(800)
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse =
                GetGrpcTestResponse(
                    id = request.id,
                    name = request.name,
                    active = request.active,
                )
        }
    }
}
