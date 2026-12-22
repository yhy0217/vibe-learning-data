package com.faire.misk.logging

import com.faire.core.env.ServiceName
import com.faire.core.env.TestAwsRegionModule
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ThreadLocalTestSessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.core.wire.WireGsonFilterModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.BlockingInterceptor
import com.faire.proto.data.UserRole
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.webserver.logging.LocaleTracerSpanLogging.TAG_LOCALE_CONTINENT
import com.faire.webserver.logging.LocaleTracerSpanLogging.TAG_LOCALE_COUNTRY
import com.faire.webserver.logging.LocaleTracerSpanLogging.TAG_LOCALE_LANGUAGE
import com.faire.webserver.logging.LocaleTracerSpanLogging.TAG_LOCALE_NAME
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.interceptors.BeforeContentEncoding
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class LocaleAnnotationLoggingInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var sessionDataProvider: ThreadLocalTestSessionDataProvider

    private lateinit var sessionToken: String

    @BeforeEach
    fun setup() {
        sessionDataProvider.setLoggedOutUser()
        sessionToken = sessionDataProvider.getOrThrow().userSessionToken.tokenId
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `locale information is logged on span and tag`() {
        callEndpoint()
        val metadata = TestInfoAppender.takeLastEntryContaining { it.message == "test log" }!!.metadata
        val tags = tracer.finishedSpans().last { it.operationName() == "http.action" }.tags()

        assertTagsInTraceLogMeta(metadata, tags, TAG_LOCALE_NAME, "en")
        assertTagsInTraceLogMeta(metadata, tags, TAG_LOCALE_LANGUAGE, "eng")
        assertTagsInTraceLogMeta(metadata, tags, TAG_LOCALE_COUNTRY, "unknown")
        assertTagsInTraceLogMeta(metadata, tags, TAG_LOCALE_CONTINENT, "unknown")
    }

    private fun callEndpoint() {
        val response = endpointInvoker.invoke(
            path = GET_PATH,
            sessionHeaderValue = sessionToken,
        )
        with(response) {
            assertThat(isSuccessful).isTrue()
            assertThat(body.string()).isEqualTo("Success")
        }
        BlockingInterceptor.INSTANCE.waitForCompletion()
    }

    private fun assertTagsInTraceLogMeta(
        logMeta: Map<String, Any>,
        tracerTags: Map<String, Any>,
        tag: String,
        value: String,
    ) {
        assertThat(logMeta[tag]).isEqualTo(value)
        assertThat(tracerTags[tag]).isEqualTo(value)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            bind<ServiceName>().toInstance(ServiceName("test-service"))

            install(TestMiskCoreModule())
            install(TestAwsRegionModule())
            install(TestAmazonS3Module)

            install(WebActionModule.create<TestAction>())

            // Add it before TracingInterceptor so we can wait for it to be done.
            multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class).to<BlockingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<RequestContextInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<UserSessionsLoggingContextInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<LocaleAnnotationLoggingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<RequestLoggingInterceptor.Factory>()

            install(object : WireGsonFilterModule() {})
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(GET_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            fun getEndpoint(): String {
                // Make sure there is at least one log line in this endpoint for the interceptor to add metadata to.
                Logger.getLogger(ProductArea.TEST).info("test log")
                return "Success"
            }
        }
    }
}

private const val GET_PATH = "/get-endpoint"
