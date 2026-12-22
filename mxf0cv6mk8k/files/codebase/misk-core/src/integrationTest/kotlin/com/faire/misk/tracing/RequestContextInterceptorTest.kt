package com.faire.misk.tracing

import com.faire.app.AppHeaders
import com.faire.core.http.InternalServicesUtils
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.Redacted
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestServiceClient
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import com.faire.misk.logging.RequestContextInterceptor
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.webserver.TracingHeaders
import com.google.common.net.HttpHeaders
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.QueryParam
import misk.web.Response
import misk.web.WebActionModule
import misk.web.actions.WebAction
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class RequestContextInterceptorTest {

    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `LoggingMDC from internal requests are added to log metadata`() {
        testRestRequestWithHeaderMap(
            httpHeadersOf(
                InternalServicesUtils.SERVICE_HEADER to "fake-service",
                LoggingMdc.ROOT_OPERATION_ID_KEY to "rop",
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to "ropt",
            ),
        )

        with(TestInfoAppender.takeLastEntry()!!) {
            assertThat(message).isEqualTo("test")
            assertThat(metadata).containsAllEntriesOf(
                mapOf(
                    LoggingMdc.OPERATION_TYPE_KEY to "http.handler",
                    LoggingMdc.ROOT_OPERATION_ID_KEY to "rop",
                    LoggingMdc.ROOT_OPERATION_TYPE_KEY to "ropt",
                ),
            )
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `LoggingMDC from external requests are not added to log metadata`() {
        testRestRequestWithHeaderMap(
            httpHeadersOf(
                LoggingMdc.ROOT_OPERATION_ID_KEY to "rop",
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to "ropt",
            ),
        )

        with(TestInfoAppender.takeLastEntry()!!) {
            assertThat(message).isEqualTo("test")
            assertThat(metadata[LoggingMdc.ROOT_OPERATION_ID_KEY]).isNotEqualTo("rop")
            assertThat(metadata[LoggingMdc.ROOT_OPERATION_TYPE_KEY]).isNotEqualTo("ropt")
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `op, pop and rop are set correctly for external requests`() {
        testRestRequestWithHeaderMap(
            httpHeadersOf(
                RequestInformation.REQUEST_ID_HEADER to "req-id42",
                LoggingMdc.OPERATION_ID_KEY to "op42",
                LoggingMdc.OPERATION_TYPE_KEY to "opType",
                LoggingMdc.PARENT_OPERATION_ID_KEY to "pop42",
                LoggingMdc.PARENT_OPERATION_TYPE_KEY to "opType",
                LoggingMdc.ROOT_OPERATION_ID_KEY to "rop42",
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to "ropType",
            ),
        )

        with(TestInfoAppender.takeLastEntry()!!) {
            assertThat(message).isEqualTo("test")

            // Infer operation type from the request
            assertThat(metadata[LoggingMdc.OPERATION_TYPE_KEY]).isEqualTo("http.handler")
            // We generate a new operation ID for the request
            assertThat(metadata[LoggingMdc.OPERATION_ID_KEY]).isNotEqualTo("req-id42")

            // No parent operation ID
            assertThat(metadata[LoggingMdc.PARENT_OPERATION_TYPE_KEY]).isNull()
            assertThat(metadata[LoggingMdc.PARENT_OPERATION_ID_KEY]).isNull()

            // Root ID is set to the request ID
            assertThat(metadata[LoggingMdc.ROOT_OPERATION_TYPE_KEY]).isEqualTo("http.handler")
            assertThat(metadata[LoggingMdc.ROOT_OPERATION_ID_KEY]).isEqualTo("req-id42")
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `op, pop and rop are set correctly for internal requests`() {
        testRestRequestWithHeaderMap(
            httpHeadersOf(
                InternalServicesUtils.SERVICE_HEADER to "fake-service",
                RequestInformation.REQUEST_ID_HEADER to "req-id42",
                LoggingMdc.OPERATION_ID_KEY to "op42",
                LoggingMdc.OPERATION_TYPE_KEY to "opType",
                LoggingMdc.PARENT_OPERATION_ID_KEY to "pop42",
                LoggingMdc.PARENT_OPERATION_TYPE_KEY to "popType",
                LoggingMdc.ROOT_OPERATION_ID_KEY to "rop42",
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to "ropType",
            ),
        )

        // x-request-id (REQUEST_ID_HEADER) is ignored. We always create a new operation ID
        // We inherit the parent operation ID (it is set by the caller) and the root operation ID
        with(TestInfoAppender.takeLastEntry()!!) {
            assertThat(message).isEqualTo("test")

            assertThat(metadata[LoggingMdc.OPERATION_TYPE_KEY]).isEqualTo("http.handler")
            assertThat(metadata[LoggingMdc.OPERATION_ID_KEY]).isNotEqualTo("req-id42")
            assertThat(metadata[LoggingMdc.OPERATION_ID_KEY]).isNotEqualTo("op42")

            assertThat(metadata[LoggingMdc.PARENT_OPERATION_ID_KEY]).isEqualTo("pop42")
            assertThat(metadata[LoggingMdc.PARENT_OPERATION_TYPE_KEY]).isEqualTo("popType")

            assertThat(metadata[LoggingMdc.ROOT_OPERATION_ID_KEY]).isEqualTo("rop42")
            assertThat(metadata[LoggingMdc.ROOT_OPERATION_TYPE_KEY]).isEqualTo("ropType")
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `request info in log meta and trace`() {
        val headerMap = httpHeadersOf(
            AppHeaders.APP_IDENTIFIER to "test_app_id",
            AppHeaders.APP_INSTALL_ID to "test_app_install_id",
            AppHeaders.APP_OS to "test_app_os",
            AppHeaders.APP_OS_VERSION to "test_app_os_version",
            AppHeaders.APP_VERSION to "1.23.456",
            RequestInformation.CLIENT_RELEASE_HEADER to "test_client_release",
            HttpHeaders.USER_AGENT to "Retailer/22.33.44 CFNetwork/13.0.7 Darwin/21.6.0 (iPadOS; 15.4; iPad; Build: 1234)",
            HttpHeaders.REFERER to "test_referrer",
            RequestInformation.CF_RAY_ID_HEADER to "test_cf_ray",
            RequestInformation.CF_EDGE_RAY_ID_HEADER to "test_cf_edge_ray",
            RequestInformation.REQUEST_ID_HEADER to "test_request_id",
        )
        testRestRequestWithHeaderMap(headerMap)

        val tagToHeader = mapOf(
            LogMetadataKeys.APP_IDENTIFIER to AppHeaders.APP_IDENTIFIER,
            LogMetadataKeys.APP_INSTALL_ID to AppHeaders.APP_INSTALL_ID,
            LogMetadataKeys.APP_OS to AppHeaders.APP_OS,
            LogMetadataKeys.APP_OS_VERSION to AppHeaders.APP_OS_VERSION,
            LogMetadataKeys.APP_VERSION to AppHeaders.APP_VERSION,

            // Hardcoded so we don't depend on UserAgentParser; more tests are done in UserAgentParserTest.
            "faire.useragent_details.app.name" to "Retailer",

            LogMetadataKeys.CLIENT_RELEASE to RequestInformation.CLIENT_RELEASE_HEADER,
            LogMetadataKeys.REQUEST_USER_AGENT to HttpHeaders.USER_AGENT,

            LogMetadataKeys.IP_ADDRESS to "127.0.0.1",
            LogMetadataKeys.REFERER to HttpHeaders.REFERER,

            LogMetadataKeys.CLOUDFLARE_RAY_ID to RequestInformation.CF_RAY_ID_HEADER,
            LogMetadataKeys.CLOUDFLARE_EDGE_RAY_ID to RequestInformation.CF_EDGE_RAY_ID_HEADER,
            LogMetadataKeys.REQUEST_ID to RequestInformation.REQUEST_ID_HEADER,
        )
        assertTagsInTraceLogMeta(tagToHeader.mapValues { headerMap[it.value] ?: it.value })
    }

    @Test
    fun `missing headers not tagged`() {
        testRestRequestWithHeaderMap(Headers.headersOf())

        assertMissingTags(
            listOf(
                LogMetadataKeys.APP_IDENTIFIER,
                LogMetadataKeys.APP_INSTALL_ID,
                LogMetadataKeys.APP_OS,
                LogMetadataKeys.APP_OS_VERSION,
                LogMetadataKeys.APP_VERSION,

                LogMetadataKeys.CLIENT_RELEASE,

                LogMetadataKeys.REFERER,

                LogMetadataKeys.CLOUDFLARE_RAY_ID,
                LogMetadataKeys.CLOUDFLARE_EDGE_RAY_ID,
                LogMetadataKeys.REQUEST_ID,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `certain fields lowercased`() {
        val appIdentifier = "TEST_APP_ID_UPPERCASE"
        val appOs = "TEST_APP_OS_UPPERCASE"
        val headerMap = httpHeadersOf(
            AppHeaders.APP_IDENTIFIER to appIdentifier,
            AppHeaders.APP_OS to appOs,
        )
        testRestRequestWithHeaderMap(headerMap)

        val tagToHeader = mapOf(
            LogMetadataKeys.APP_IDENTIFIER to appIdentifier.lowercase(),
            LogMetadataKeys.APP_OS to appOs.lowercase(),
        )
        assertTagsInTraceLogMeta(tagToHeader.mapValues { headerMap[it.value] ?: it.value })
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `app version with +`() {
        val appVersion = "2.22.0+2314"
        val processedAppVersion = "2.22.0"
        val headerMap = httpHeadersOf(AppHeaders.APP_VERSION to appVersion)
        testRestRequestWithHeaderMap(headerMap)

        val tagToHeader = mapOf(
            LogMetadataKeys.APP_VERSION to processedAppVersion,
        )
        assertTagsInTraceLogMeta(tagToHeader.mapValues { headerMap[it.value] ?: it.value })
    }

    @Test
    fun `untemplated paths are tagged as untemplated`() {
        val response = endpointInvoker.invoke("/api/path_does_not_exist")
        assertThat(response.code).isEqualTo(404)

        val span = tracer.getHttpActionSpan()
        val tracerTags = span.tags()
        assertThat(tracerTags[LogMetadataKeys.REQUEST_PATHNAME])
            .isEqualTo(untemplatedPath)
    }

    @Test
    fun `redacted query params are redacted in trace request url`() {
        val response = endpointInvoker.invoke(
            path = path,
            queries = mapOf("visible" to "1", "secret" to "2"),
        )
        assertThat(response.code).isEqualTo(200)

        val tracerTags = tracer.getHttpActionSpan().tags()
        assertThat(tracerTags[LogMetadataKeys.REQUEST_URL] as String)
            .endsWith("$path?visible=1&secret=[redacted]")
    }

    private fun assertTagsInTraceLogMeta(tagValueMap: Map<String, String>) {
        val span = tracer.getHttpActionSpan()
        val tracerTags = span.tags()
        val logMeta = TestInfoAppender.takeLastEntry()?.metadata

        for ((tag, value) in tagValueMap) {
            assertThat(tracerTags[tag]).isEqualTo(value)
            assertThat(logMeta?.get(tag)).isEqualTo(value)
        }
    }

    private fun assertMissingTags(tagList: List<String>) {
        val spans = tracer.finishedSpans()
        val tracerTags = spans.last().tags()
        val logMeta = TestInfoAppender.takeLastEntry()?.metadata

        for (tag in tagList) {
            assertThat(tracerTags.containsKey(tag)).isFalse()
            assertThat(logMeta?.get(tag)).isNull()
        }
    }

    private fun testRestRequestWithHeaderMap(headers: Headers) {
        val response = endpointInvoker.invoke(path, headers = headers)
        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers).anyMatch { it.first == TracingHeaders.HEADER_FAIRE_OPERATION }
        assertThat(response.headers).anyMatch { it.first == TracingHeaders.HEADER_B3_TRACE }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `LoggingMDC from internal requests are added to log metadata via gRPC`() {
        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)
        val expectedResponse = GetGrpcTestResponse(123L, "name", true)

        val call = client.GetGrpcTest()

        val response = call.executeBlocking(request)
        assertThat(response).isEqualTo(expectedResponse)

        with(TestInfoAppender.takeLastEntry()!!) {
            assertThat(message).isEqualTo("test")
            assertThat(metadata).containsAllEntriesOf(
                mapOf(
                    LoggingMdc.OPERATION_TYPE_KEY to "grpc.handler",
                ),
            )
        }
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestRestAction>())
            install(WebActionModule.create<TestGrpcAction>())

            multibind<NetworkInterceptor.Factory>().to<RequestContextInterceptor.Factory>()
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestRestAction @Inject constructor() : WebAction {
            private val logger = Logger.getLogger(ProductArea.TEST)

            @Get(path)
            @Unauthenticated
            fun call(
                @QueryParam("visible") visible: String?,
                @Redacted @QueryParam("secret") secret: String?,
            ): Response<String> {
                logger.info("test", mapOf("hasVisible" to (visible != null), "hasSecret" to (secret != null)))
                return Response("Hello, world!")
            }
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestGrpcAction @Inject constructor() : WebAction, TestServiceGetGrpcTestBlockingServer {
            private val logger = Logger.getLogger(ProductArea.TEST)

            @Unauthenticated
            override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse {
                logger.info("test")

                return GetGrpcTestResponse(
                    id = request.id,
                    name = request.name,
                    active = request.active,
                )
            }
        }
    }
}

private const val path = "/call/trace"
private const val untemplatedPath = "/{path:.*}"

private const val HTTP_ACTION_OPERATION = "http.action"
private val SPAN_FINISH_TIMEOUT: Duration = Duration.ofSeconds(5)

private fun MockTracer.getHttpActionSpan(): MockSpan {
    Awaitility.await()
        .atMost(SPAN_FINISH_TIMEOUT)
        .until { finishedSpans().any { it.operationName() == HTTP_ACTION_OPERATION } }
    return finishedSpans().single { it.operationName() == HTTP_ACTION_OPERATION }
}
