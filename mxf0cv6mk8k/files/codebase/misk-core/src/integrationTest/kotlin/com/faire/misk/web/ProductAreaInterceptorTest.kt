package com.faire.misk.web

import com.faire.core.logging.LogMetadataKeys.PRODUCT_AREA
import com.faire.core.logging.LogMetadataKeys.STATIC_PRODUCT_AREA
import com.faire.core.logging.Logger
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.StaticProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.loggingMetadata
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class ProductAreaInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `product areas are correctly set on logs`() {
        val testPA = ProductAreaTagProvider.of(ProductArea.TEST)
        val infraPA = StaticProductAreaTagProvider.of(ProductArea.AWS_INFRA)

        assertThat(endpointInvoker.invoke(path).code).isEqualTo(200)

        val logMetadata = TestErrorAppender.takeLastEntry()!!.metadata
        assertThat(logMetadata).containsAllEntriesOf(testPA.loggingMetadata())
        assertThat(logMetadata).containsEntry(PRODUCT_AREA, testPA.normalizedName)
        assertThat(logMetadata).containsAllEntriesOf(infraPA.loggingMetadata())
        assertThat(logMetadata).containsEntry(STATIC_PRODUCT_AREA, infraPA.normalizedName)

        val spanTags = tracer.getHttpActionSpan().tags()
        assertThat(spanTags).containsAllEntriesOf(testPA.loggingMetadata())
        assertThat(spanTags).containsValue(testPA.normalizedName)
        assertThat(spanTags).doesNotContainValue(infraPA.normalizedName)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            private val logger = Logger.getLogger(ProductArea.AWS_INFRA)

            @Get(path)
            @Unauthenticated
            fun call(): String {
                logger.error("a test log")
                return "Hello, world"
            }
        }
    }
}

private const val path = "/call/productarea"

private fun MockTracer.getHttpActionSpan(): MockSpan {
    return finishedSpans().single { it.operationName() == "http.action" }
}
