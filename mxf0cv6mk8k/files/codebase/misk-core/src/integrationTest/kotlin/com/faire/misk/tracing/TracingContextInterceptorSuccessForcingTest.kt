package com.faire.misk.tracing

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestEndpointInvoker
import io.opentracing.tag.Tags
import jakarta.inject.Inject
import misk.testing.ConcurrentMockTracer
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class TracingContextInterceptorSuccessForcingTest {

    @MiskTestModule
    private val module = TracingContextInterceptorTestModule(successForcing = true)

    @Inject
    private lateinit var tracer: ConcurrentMockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `trace span is not an error when 500 is returned`() {
        val response = endpointInvoker.invoke(TracingContextInterceptorTestPaths.ERROR_PATH)
        assertThat(response.code).isEqualTo(500)

        val tracerTags = tracer.take("servlet.request").tags()
        assertThat(tracerTags[Tags.ERROR.key] as Boolean).isFalse()
        // Clears the error request log.
        TestErrorAppender.busyPollLastEntry()
    }

    @Test
    fun `trace span is still an error when an uncaught exception is raised`() {
        val response = endpointInvoker.invoke(TracingContextInterceptorTestPaths.EXCEPTION_PATH)
        assertThat(response.code).isEqualTo(500)

        val tracerTags = tracer.take("servlet.request").tags()
        assertThat(tracerTags[Tags.ERROR.key] as Boolean).isTrue()
        // Clears the error request log.
        TestErrorAppender.busyPollLastEntry()
    }
}
