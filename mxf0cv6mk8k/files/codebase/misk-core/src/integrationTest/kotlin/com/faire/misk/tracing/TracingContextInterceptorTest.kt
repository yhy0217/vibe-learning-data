package com.faire.misk.tracing

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestServiceClient
import datadog.trace.api.DDTags
import io.opentracing.tag.Tags
import jakarta.inject.Inject
import misk.testing.ConcurrentMockTracer
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class TracingContextInterceptorTest {

    @MiskTestModule
    private val module = TracingContextInterceptorTestModule(successForcing = false)

    @Inject
    private lateinit var tracer: ConcurrentMockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `trace span has correct RESOURCE_NAME via HTTP`() {
        val response = endpointInvoker.invoke("${TracingContextInterceptorTestPaths.BASE_PATH}/123")
        assertThat(response.code).isEqualTo(200)

        val tracerTags = tracer.take("servlet.request").tags()

        assertThat(tracerTags[DDTags.RESOURCE_NAME]).isEqualTo("GET ${TracingContextInterceptorTestPaths.PATH}")
    }

    @Test
    fun `trace span has correct RESOURCE_NAME via HTTP when requested a valid path returning 404`() {
        val response = endpointInvoker.invoke(TracingContextInterceptorTestPaths.NOT_FOUND_PATH)
        assertThat(response.code).isEqualTo(404)

        val tracerTags = tracer.take("servlet.request").tags()
        assertThat(tracerTags[DDTags.RESOURCE_NAME]).isEqualTo("GET ${TracingContextInterceptorTestPaths.NOT_FOUND_PATH}")
    }

    @Test
    fun `trace span has correct RESOURCE_NAME via HTTP when requested an invalid path`() {
        val response = endpointInvoker.invoke("/invalid")
        assertThat(response.code).isEqualTo(404)

        val tracerTags = tracer.take("servlet.request").tags()
        assertThat(tracerTags[DDTags.RESOURCE_NAME]).isEqualTo("404")
    }

    @Test
    fun `trace span has correct RESOURCE_NAME via GRPC`() {
        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)
        val expectedResponse = GetGrpcTestResponse(123L, "name", true)

        val call = client.GetGrpcTest()
        val response = call.executeBlocking(request)
        assertThat(response).isEqualTo(expectedResponse)

        val tracerTags = tracer.take("servlet.request").tags()
        assertThat(tracerTags[DDTags.RESOURCE_NAME]).isEqualTo("POST ${call.method.path}")
    }

    @Test
    fun `trace span is an error when 500 is returned`() {
        val response = endpointInvoker.invoke(TracingContextInterceptorTestPaths.ERROR_PATH)
        assertThat(response.code).isEqualTo(500)

        val tracerTags = tracer.take("servlet.request").tags()
        assertThat(tracerTags[Tags.ERROR.key] as Boolean).isTrue()
        TestErrorAppender.busyPollLastEntry()
    }

    @Test
    fun `trace span is an error when an uncaught exception is raised`() {
        val response = endpointInvoker.invoke(TracingContextInterceptorTestPaths.EXCEPTION_PATH)
        assertThat(response.code).isEqualTo(500)

        val tracerTags = tracer.take("servlet.request").tags()
        assertThat(tracerTags[Tags.ERROR.key] as Boolean).isTrue()
        TestErrorAppender.busyPollLastEntry()
    }
}
