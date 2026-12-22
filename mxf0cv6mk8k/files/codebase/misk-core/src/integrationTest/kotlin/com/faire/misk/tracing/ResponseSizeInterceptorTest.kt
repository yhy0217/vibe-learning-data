package com.faire.misk.tracing

import com.faire.app.AppHeaders
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.metrics.FakeMetricsClient
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestServiceClient
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import com.faire.misk.web.BlockingInterceptor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.TestComplexMessage
import com.faire.webserver.metrics.ResponseBodySizeMetric
import com.faire.webserver.metrics.ResponseBodySizeMetric.Labels
import com.faire.webserver.metrics.StatusCodeFamily
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.Post
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import javax.ws.rs.core.MediaType

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class ResponseSizeInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @BeforeEach
    fun setup() {
        metricsClient.resetMetrics()
    }

    @Test
    fun `basic json path content length`() {
        val path = WITH_PATH
        endpointInvoker.get(path)

        val length = 146L
        assertMetric(value = length, path = path)
    }

    @Test
    fun `templated path content length`() {
        val response = endpointInvoker.get("/api/with/qux?foo=bar")

        val length = response.body.contentLength()
        assertMetric(value = length, path = WITH_TEMPLATE)
    }

    @Test
    fun `basic json path media type`() {
        val path = WITH_PATH
        val response = endpointInvoker.get<TestComplexMessage>(path)
        val length = 146L

        assertThat(response).isEqualTo(TestComplexMessage(WITH_PATH)) // Didn't alter response
        assertMetric(value = length, path = path)
    }

    @Test
    fun `an Android request`() {
        val path = WITH_PATH
        endpointInvoker.get(
            path = path,
            headers = httpHeadersOf(AppHeaders.APP_OS to AppHeaders.APP_OS_ANDROID),
        )
        val length = 146L

        assertMetric(value = length, path = path, appPlatform = AppHeaders.APP_OS_ANDROID)
    }

    @Test
    fun `a post`() {
        val path = POST
        val method = "POST"
        val length = 146L

        endpointInvoker.post(POST, TestComplexMessage("foo"))
        assertMetric(value = length, path = path, method = method)
    }

    @Test
    fun `a GRPC call`() {
        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)
        val expectedResponse = GetGrpcTestResponse(123L, "name", true)

        val call = client.GetGrpcTest()
        val grpcPath = call.method.path
        val response = call.executeBlocking(request)
        val length = 15L

        assertThat(response).isEqualTo(expectedResponse)
        assertMetric(value = length, path = grpcPath, method = "POST", mediaType = "application/grpc")
    }

    private fun assertMetric(
        value: Long,
        path: String,
        method: String = "GET",
        code: Int = 200,
        mediaType: String? = MediaType.APPLICATION_JSON,
        appPlatform: String = "unknown",
    ) {
        BlockingInterceptor.INSTANCE.waitForCompletion() // Wait for the metric to be sent

        assertThatMetric(ResponseBodySizeMetric)
            .withLabels(
                Labels.APP_OS withValue appPlatform,
                Labels.MEDIA_TYPE withValue mediaType,
                Labels.METHOD withValue method,
                Labels.PATH withValue path,
                Labels.STATUS_CODE_FAMILY withValue StatusCodeFamily.fromStatusCode(code),
            ).hasSumValueOf(value)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())

            multibind<NetworkInterceptor.Factory>().to<BlockingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<ResponseSizeInterceptor.Factory>()

            install(WebActionModule.create<TestRestAction>())
            install(WebActionModule.create<TestGrpcAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestGrpcAction @Inject constructor() : WebAction, TestServiceGetGrpcTestBlockingServer {
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse =
                GetGrpcTestResponse(
                    id = request.id,
                    name = request.name,
                    active = request.active,
                )
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestRestAction @Inject constructor() : WebAction {
            @Get(WITH_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            fun withPathAnnotation(): Response<TestComplexMessage> {
                return Response(TestComplexMessage(token = WITH_PATH))
            }

            @Get(WITH_TEMPLATE)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            fun withTemplate(): Response<TestComplexMessage> {
                return Response(TestComplexMessage(token = WITH_TEMPLATE))
            }

            @Post(POST)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            fun withPost(): Response<TestComplexMessage> {
                return Response(TestComplexMessage(token = POST))
            }

            @Post(POST_NO_MEDIA_TYPE)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            fun noMediaType(): TestComplexMessage? {
                return null
            }
        }
    }
}

private const val WITH_PATH = "/api/with"
private const val WITH_TEMPLATE = "/api/with/{var}"
private const val POST = "/api/post"
private const val POST_NO_MEDIA_TYPE = "/api/post/response"
