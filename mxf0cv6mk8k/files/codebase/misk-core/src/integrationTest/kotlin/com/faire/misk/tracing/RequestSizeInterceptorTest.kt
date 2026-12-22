package com.faire.misk.tracing

import com.faire.core.encode.Gzip
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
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
import com.faire.webserver.metrics.RequestBodySizeMetric
import com.faire.webserver.metrics.RequestBodySizeMetric.Labels
import com.faire.webserver.metrics.StatusCodeFamily
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.Post
import misk.web.RequestBody
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class RequestSizeInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `a get`() {
        val path = WITH_PATH
        endpointInvoker.get(path)

        // GET requests don't have a body, so the size of that "body" is 0
        assertMetric(
            value = 0,
            path = path,
        )
    }

    @Test
    fun `a post`() {
        val path = POST
        val method = "POST"

        val request = TestComplexMessage("foo")
        endpointInvoker.post(POST, request)
        assertMetric(
            value = gson.toJson(request).length.toLong(),
            path = path,
            method = method,
        )
    }

    @Test
    fun `a GRPC call`() {
        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)
        val expectedResponse = GetGrpcTestResponse(123L, "name", true)

        val call = client.GetGrpcTest()
        val grpcPath = call.method.path
        val response = call.executeBlocking(request)
        val gzipEncodedRequest = Gzip.encode(GetGrpcTestRequest.ADAPTER.encode(request))

        assertThat(response).isEqualTo(expectedResponse)
        assertMetric(
            // Wire writes one byte for the compressed flag (0 or 1), and then the size of the message as
            // an Int (4 bytes), followed by the actual compressed proto.
            value = 1L + 4L + gzipEncodedRequest.size,
            path = grpcPath,
            method = "POST",
        )
    }

    private fun assertMetric(
        value: Long,
        path: String,
        method: String = "GET",
        code: Int = 200,
        appPlatform: String = "unknown",
    ) {
        BlockingInterceptor.INSTANCE.waitForCompletion() // Wait for the metric to be sent

        assertThatMetric(RequestBodySizeMetric)
            .withLabels(
                Labels.APP_OS withValue appPlatform,
                Labels.METHOD withValue method,
                Labels.PATH withValue path,
                Labels.STATUS_CODE_FAMILY withValue StatusCodeFamily.fromStatusCode(code),
            ).hasSumValueOf(value)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())

            multibind<NetworkInterceptor.Factory>().to<BlockingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<RequestSizeInterceptor.Factory>()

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

            @Post(POST)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            fun withPost(
                @RequestBody request: TestComplexMessage,
            ): Response<TestComplexMessage> {
                logger.info("Called withPost with $request")
                return Response(TestComplexMessage(token = POST))
            }
        }
    }
}

private const val WITH_PATH = "/api/with"
private const val POST = "/api/post"
