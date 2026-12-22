package com.faire.misk.logging

import com.faire.api.ApiException
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.LOCALE_OVERRIDE_HEADER_NAME
import com.faire.core.session.SecurityInfoHeaders
import com.faire.core.session.UserSession
import com.faire.core.time.TestClock
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.localization.LocaleKey
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestServiceClient
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.TestRequest
import com.faire.proto.data.TestResponse
import com.faire.proto.data.UserRole
import com.faire.proto.test.data.ConverterWithSensitiveFieldsTest
import com.faire.scope.ActionLoggingMetadata
import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import com.faire.settings.SecuritySetting.ENABLE_REQUEST_RESPONSE_BODY_LOGGING
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.webserver.Apdex
import com.faire.webserver.ExtraMediaTypes
import com.google.gson.JsonParser
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.ApplicationInterceptor
import misk.asAction
import misk.scope.ActionScoped
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.DispatchMechanism
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.Response
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.LivenessCheckAction
import misk.web.actions.ReadinessCheckAction
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapper
import misk.web.exceptions.ExceptionMapperModule
import misk.web.mediatype.MediaTypes
import misk.web.toResponseBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.InstanceOfAssertFactories
import org.assertj.core.data.MapEntry
import org.jetbrains.annotations.PropertyKey
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.charset.Charset
import java.util.concurrent.atomic.AtomicReference

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class RequestLoggingInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var requestLoggingInterceptorFactory: RequestLoggingInterceptor.Factory

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var exceptionMdcCapture: ExceptionMdcCapture

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs have the right http code`() {
        endpointInvoker.invoke(BAD_REQUEST_PATH)
        val warningResponseLog = TestWarningAppender.removeLastMessageContaining("RESPONSE")
        assertThat(warningResponseLog).contains("status=400")

        endpointInvoker.invoke(SERVER_ERROR_PATH)
        // 500 status codes or higher are logged as errors
        val errorResponseLog = TestErrorAppender.removeLastMessageContaining("RESPONSE")
        assertThat(errorResponseLog).contains("status=500")
    }

    @Test
    fun `misk exception logs retain request operation context`() {
        exceptionMdcCapture.clear()

        endpointInvoker.invoke(CONTEXT_CAPTURING_ERROR_PATH)
        TestErrorAppender.removeLastMessageContaining(CONTEXT_CAPTURING_ERROR_PATH)

        assertThat(exceptionMdcCapture.get())
            .containsKeys(
                LoggingMdc.OPERATION_ID_KEY,
                LoggingMdc.ROOT_OPERATION_ID_KEY,
            )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs can have the response body as metadata`() {
        endpointInvoker.invokeJsonGet(LOG_RESPONSE_PATH)
        var infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_RESPONSE_PATH) }

        assertThat(infoResponseLog.message).contains(LOG_RESPONSE_PATH)
        assertThat(infoResponseLog.metadata).contains(
            MapEntry.entry(
                "http.response.data",
                LOG_RESPONSE_PATH.asTestResponseJson(),
            ),
        )

        endpointInvoker.invokeJsonGet(DO_NOT_LOG_RESPONSE_PATH)
        infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(DO_NOT_LOG_RESPONSE_PATH) }

        assertThat(infoResponseLog.message).contains(DO_NOT_LOG_RESPONSE_PATH)
        assertThat(infoResponseLog.metadata).doesNotContainKey("http.response.data")

        endpointInvoker.invokeJsonGet(BAD_REQUEST_PATH)
        val warningResponseLog = TestWarningAppender.busyPollLastEntryContaining { it.message.contains(BAD_REQUEST_PATH) }

        // All access logs for errors (4xx/5xx) should have the response as metadata
        assertThat(warningResponseLog.message).contains(BAD_REQUEST_PATH)
        assertThat(warningResponseLog.metadata).contains(
            MapEntry.entry(
                "http.response.data",
                """{"status_code":400,"status_type":"Bad Request",""" +
                    """"message":"This endpoints always throws a bad request","entity_tokens":[]}""",
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs can have the response body as metadata, when requesting protobuf`() {
        endpointInvoker.invokeProtoGet(LOG_RESPONSE_PATH)
        var infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_RESPONSE_PATH) }

        assertThat(infoResponseLog.message).contains(LOG_RESPONSE_PATH)
        assertThat(infoResponseLog.metadata).contains(
            MapEntry.entry(
                "http.response.data",
                LOG_RESPONSE_PATH.asTestResponseJson(),
            ),
        )

        endpointInvoker.invokeProtoGet(DO_NOT_LOG_RESPONSE_PATH)
        infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(DO_NOT_LOG_RESPONSE_PATH) }

        assertThat(infoResponseLog.message).contains(DO_NOT_LOG_RESPONSE_PATH)
        assertThat(infoResponseLog.metadata).doesNotContainKey("http.response.data")

        endpointInvoker.invokeProtoGet(BAD_REQUEST_PATH)
        val warningResponseLog = TestWarningAppender.busyPollLastEntryContaining { it.message.contains(BAD_REQUEST_PATH) }

        // All access logs for errors (4xx/5xx) should have the response as metadata
        assertThat(warningResponseLog.message).contains(BAD_REQUEST_PATH)
        assertThat(warningResponseLog.metadata).contains(
            MapEntry.entry(
                "http.response.data",
                """{"status_code":400,"status_type":"Bad Request",""" +
                    """"message":"This endpoints always throws a bad request","entity_tokens":[]}""",
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs don't have the response body as metadata when setting enabled`() {
        settingsMutator.writeSingleValue(ENABLE_REQUEST_RESPONSE_BODY_LOGGING, false)

        endpointInvoker.invokeJsonGet(LOG_RESPONSE_PATH)
        val infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_RESPONSE_PATH) }

        assertThat(infoResponseLog.message).contains(LOG_RESPONSE_PATH)
        assertThat(infoResponseLog.metadata).doesNotContain(
            MapEntry.entry(
                "http.response.data",
                LOG_RESPONSE_PATH.asTestResponseJson(),
            ),
        )

        endpointInvoker.invokeJsonGet(BAD_REQUEST_PATH)
        val warningResponseLog = TestWarningAppender.busyPollLastEntryContaining { it.message.contains(BAD_REQUEST_PATH) }

        assertThat(warningResponseLog.message).contains(BAD_REQUEST_PATH)
        assertThat(warningResponseLog.metadata).doesNotContain(
            MapEntry.entry(
                "http.response.data",
                """{"status_code":400,"status_type":"Bad Request",""" +
                    """"message":"This endpoints always throws a bad request","entity_tokens":[]}""",
            ),
        )

        endpointInvoker.invokeProtoGet(LOG_RESPONSE_PATH)
        val infoResponseLogProto = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_RESPONSE_PATH) }

        assertThat(infoResponseLogProto.message).contains(LOG_RESPONSE_PATH)
        assertThat(infoResponseLogProto.metadata).doesNotContain(
            MapEntry.entry(
                "http.response.data",
                LOG_RESPONSE_PATH.asTestResponseJson(),
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `service exception responses contain a formatted and localized message`() {
        val response = endpointInvoker.invokeProtoPost(SERVICE_EXCEPTION_PATH)

        assertThat(response.code).isEqualTo(400)
        assertThat(response.message).isEqualTo("Bad Request")

        val responseBody = response.body.source().readString(Charset.defaultCharset())
        assertThat(responseBody).contains("Test message with placeholder 10")

        val warningResponseLog = TestWarningAppender.removeLastMessageContaining("RESPONSE")
        assertThat(warningResponseLog).contains("status=400")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs can contain additional action scoped metadata`() {
        endpointInvoker.invokeJsonGet(LOG_RESPONSE_PATH)
        var infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_RESPONSE_PATH) }

        assertThat(infoResponseLog.message).contains(LOG_RESPONSE_PATH)
        assertThat(infoResponseLog.metadata).containsEntry("faire.key", "value")

        // The metadata should not persist across action scopes (ie requests)
        endpointInvoker.invokeJsonGet(DO_NOT_LOG_RESPONSE_PATH)
        infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(DO_NOT_LOG_RESPONSE_PATH) }

        assertThat(infoResponseLog.message).contains(DO_NOT_LOG_RESPONSE_PATH)
        assertThat(infoResponseLog.metadata).doesNotContainKey("faire.key")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `the http action span can contain additional action scoped metadata`() {
        endpointInvoker.invokeJsonGet(LOG_RESPONSE_PATH)
        // Make sure everything has flushed from the request before we try to get the finished tracer spans
        TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_RESPONSE_PATH) }

        val span = tracer.finishedSpans().single { it.operationName() == "http.action" }
        assertThat(span.tags()).containsEntry("faire.key", "value")
    }

    @Test
    fun `Misk actions don't log access`() {
        val miskActions = setOf(
            LivenessCheckAction::livenessCheck.asAction(DispatchMechanism.GET),
            ReadinessCheckAction::readinessCheck.asAction(DispatchMechanism.GET),
        )
        for (miskAction in miskActions) {
            assertThat(requestLoggingInterceptorFactory.create(miskAction)).isNull()
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs can have the request body as metadata`() {
        endpointInvoker.invokeJsonPost(LOG_REQUEST_PATH)
        var infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_REQUEST_PATH) }

        assertThat(infoResponseLog.message).contains(LOG_REQUEST_PATH)
        assertThat(infoResponseLog.metadata).contains(
            MapEntry.entry(
                "http.request.data",
                LOG_REQUEST_PATH.asTestResponseJson(),
            ),
        )

        endpointInvoker.invokeJsonPost(DO_NOT_LOG_REQUEST_PATH)
        infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(DO_NOT_LOG_REQUEST_PATH) }

        assertThat(infoResponseLog.message).contains(DO_NOT_LOG_REQUEST_PATH)
        assertThat(infoResponseLog.metadata).doesNotContainKey("http.request.data")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs can have the request body as metadata, when requesting protobuf`() {
        endpointInvoker.invokeProtoPost(LOG_REQUEST_PATH)
        var infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_REQUEST_PATH) }

        assertThat(infoResponseLog.metadata).contains(
            MapEntry.entry(
                "http.request.data",
                LOG_REQUEST_PATH.asTestResponseJson(),
            ),
        )

        endpointInvoker.invokeProtoPost(DO_NOT_LOG_REQUEST_PATH)
        infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(DO_NOT_LOG_REQUEST_PATH) }

        assertThat(infoResponseLog.message).contains(DO_NOT_LOG_REQUEST_PATH)
        assertThat(infoResponseLog.metadata).doesNotContainKey("http.request.data")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs do not have request body as metadata when setting is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_REQUEST_RESPONSE_BODY_LOGGING, false)

        endpointInvoker.invokeJsonPost(LOG_REQUEST_PATH)
        val infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_REQUEST_PATH) }

        assertThat(infoResponseLog.message).contains(LOG_REQUEST_PATH)
        assertThat(infoResponseLog.metadata).doesNotContain(
            MapEntry.entry(
                "http.request.data",
                LOG_REQUEST_PATH.asTestResponseJson(),
            ),
        )

        endpointInvoker.invokeProtoPost(LOG_REQUEST_PATH)
        val infoResponseLogProto = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(LOG_REQUEST_PATH) }

        assertThat(infoResponseLogProto.metadata).doesNotContain(
            MapEntry.entry(
                "http.request.data",
                LOG_REQUEST_PATH.asTestResponseJson(),
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `unannotated endpoints do not log request body`() {
        endpointInvoker.invokeJsonPost(NO_ANNOTATION_REQUEST_PATH)
        val infoResponseLog = TestInfoAppender.busyPollLastEntryContaining {
            it.message.contains(NO_ANNOTATION_REQUEST_PATH)
        }

        assertThat(infoResponseLog.message).contains(NO_ANNOTATION_REQUEST_PATH)
        assertThat(infoResponseLog.metadata).doesNotContainKey("http.request.data")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `sensitive and redacted proto fields are redacted in logged request bodies`() {
        val response = endpointInvoker.post(
            path = LOG_SENSITIVE_REQUEST_PATH,
            request = SENSITIVE_PROTO,
            headers = httpHeadersOf("Accept" to "application/json"),
        )
        assertThat(response.isSuccessful).isTrue()

        val infoResponseLog = TestInfoAppender.busyPollLastEntryContaining {
            it.message.contains(LOG_SENSITIVE_REQUEST_PATH)
        }
        assertRedactedLoggedBody(infoResponseLog.metadata["http.request.data"] as String)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `sensitive and redacted proto fields are redacted in logged response bodies`() {
        endpointInvoker.invokeJsonGet(LOG_SENSITIVE_RESPONSE_PATH)
        val infoResponseLog = TestInfoAppender.busyPollLastEntryContaining {
            it.message.contains(LOG_SENSITIVE_RESPONSE_PATH)
        }
        assertRedactedLoggedBody(infoResponseLog.metadata["http.response.data"] as String)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `path template is logged correctly`() {
        endpointInvoker.invoke(BAD_REQUEST_PATH)
        val warningResponseLog = TestWarningAppender.busyPollLastEntryContaining { it.message.contains(BAD_REQUEST_PATH) }
        assertThat(warningResponseLog.metadata).contains(MapEntry.entry("http.request.pathname", "/bad-request-exception"))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `security info is tagged`() {
        val headersMap = httpHeadersOf(
            SecurityInfoHeaders.JA3_FINGERPRINT_HEADER to "testfingerprint",
            SecurityInfoHeaders.JA4_FINGERPRINT_HEADER to "testfingerprint4",
            SecurityInfoHeaders.VERIFIED_BOT_HEADER to "false",
            SecurityInfoHeaders.BOT_SCORE_HEADER to "15",
            SecurityInfoHeaders.FLAG_MFA_HEADER to "true",
            SecurityInfoHeaders.CLOUDFLARE_THREAT_SCORE_HEADER to "25",
            SecurityInfoHeaders.CLOUDFLARE_JS_DETECTION_PASSED_HEADER to "true",
            SecurityInfoHeaders.VERIFIED_BOT_CATEGORY_HEADER to "AI Assistant",
            SecurityInfoHeaders.SIGNATURE_AGENT_HEADER to "\"https://chatgpt.com\"",
            SecurityInfoHeaders.BOT_DETECTION_IDS_HEADER to "119853733,129220581",
        )

        endpointInvoker.invoke(
            path = BAD_REQUEST_PATH,
            headers = headersMap,
        )
        val warningResponseLog = TestWarningAppender.busyPollLastEntryContaining { it.message.contains(BAD_REQUEST_PATH) }

        assertThat(warningResponseLog).isNotNull()
        assertThat(warningResponseLog.metadata[LogMetadataKeys.JA3_FINGERPRINT]).isEqualTo("testfingerprint")
        assertThat(warningResponseLog.metadata[LogMetadataKeys.BOT_PROTECTION_VERIFIED_BOT]).isEqualTo("false")
        assertThat(warningResponseLog.metadata[LogMetadataKeys.BOT_PROTECTION_BOT_SCORE]).isEqualTo(15.toShort())
        assertThat(warningResponseLog.metadata[LogMetadataKeys.SHOULD_FLAG_FOR_MFA])
            .asInstanceOf(InstanceOfAssertFactories.BOOLEAN).isTrue()
        assertThat(warningResponseLog.metadata[LogMetadataKeys.CLOUDFLARE_THREAT_SCORE]).isEqualTo(25.toShort())
        assertThat(warningResponseLog.metadata[LogMetadataKeys.CLOUDFLARE_JS_DETECTION_PASSED])
            .asInstanceOf(InstanceOfAssertFactories.BOOLEAN).isEqualTo(true)
        assertThat(warningResponseLog.metadata[LogMetadataKeys.JA4_FINGERPRINT]).isEqualTo("testfingerprint4")
        assertThat(warningResponseLog.metadata[LogMetadataKeys.BOT_PROTECTION_VERIFIED_BOT_CATEGORY])
            .isEqualTo("AI Assistant")
        assertThat(warningResponseLog.metadata[LogMetadataKeys.REQUEST_SIGNATURE_AGENT])
            .isEqualTo("\"https://chatgpt.com\"")
        assertThat(warningResponseLog.metadata[LogMetadataKeys.BOT_PROTECTION_DETECTION_IDS])
            .isEqualTo(listOf(119853733L, 129220581L))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `fetch metadata and client hints are tagged`() {
        val headersMap = httpHeadersOf(
            "Sec-Fetch-Site" to "same-origin",
            "Sec-Fetch-Mode" to "navigate",
            "Sec-Fetch-User" to "?1",
            "Sec-Fetch-Dest" to "document",
            "Sec-CH-UA" to "\"Google Chrome\";v=\"155\", \"Chromium\";v=\"155\"",
            "Sec-CH-UA-Mobile" to "?0",
            "Sec-CH-UA-Platform" to "\"Windows\"",
        )

        endpointInvoker.invoke(
            path = BAD_REQUEST_PATH,
            headers = headersMap,
        )
        val warningResponseLog = TestWarningAppender.busyPollLastEntryContaining { it.message.contains(BAD_REQUEST_PATH) }

        assertThat(warningResponseLog.metadata).containsAllEntriesOf(
            mapOf(
                LogMetadataKeys.REQUEST_SEC_FETCH_SITE to "same-origin",
                LogMetadataKeys.REQUEST_SEC_FETCH_MODE to "navigate",
                LogMetadataKeys.REQUEST_SEC_FETCH_USER to "?1",
                LogMetadataKeys.REQUEST_SEC_FETCH_DEST to "document",
                LogMetadataKeys.REQUEST_CLIENT_HINTS_UA to "\"Google Chrome\";v=\"155\", \"Chromium\";v=\"155\"",
                LogMetadataKeys.REQUEST_CLIENT_HINTS_UA_MOBILE to "?0",
                LogMetadataKeys.REQUEST_CLIENT_HINTS_UA_PLATFORM to "\"Windows\"",
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `mdc is discarded for external calls`() {
        endpointInvoker.invoke(
            path = BAD_REQUEST_PATH,
            headers = httpHeadersOf(LoggingMdc.JOB_CLASS_NAME_KEY to "test-job"),
        )
        val warningResponseLog = TestWarningAppender.busyPollLastEntryContaining { it.message.contains(BAD_REQUEST_PATH) }

        assertThat(warningResponseLog).isNotNull()
        assertThat(warningResponseLog.metadata[LoggingMdc.JOB_CLASS_NAME_KEY]).isNull()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `mdc is decoded and logged correctly for s2s calls`() {
        endpointInvoker.invoke(
            path = BAD_REQUEST_PATH,
            service = "fake-service",
            headers = httpHeadersOf(LoggingMdc.JOB_CLASS_NAME_KEY to "test+job"),
        )
        val warningResponseLog = TestWarningAppender.busyPollLastEntryContaining { it.message.contains(BAD_REQUEST_PATH) }

        assertThat(warningResponseLog).isNotNull()
        assertThat(warningResponseLog.metadata[LoggingMdc.JOB_CLASS_NAME_KEY]).isEqualTo("test job")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `session info is logged`() {
        endpointInvoker.invoke(ROBOT_PATH)
        val infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains(ROBOT_PATH) }
        assertThat(infoResponseLog).isNotNull()
        assertThat(infoResponseLog.metadata[LogMetadataKeys.SESSION_USER_TYPE]).isEqualTo("ROBOT")
    }

    @ParameterizedTest
    @ValueSource(ints = [400, 404, 500, 503])
    @WithLogLevel(LogLevel.INFO)
    fun `non-2xx HTTP status code using Misk Response is properly logged as warning or error`(statusCode: Int) {
        endpointInvoker.invoke(NON_2xx_USING_MISK_RESPONSE_PATH, queries = mapOf("statusCode" to statusCode.toString()))
        val lastResponseLog = if (statusCode in 400..499) {
            TestWarningAppender.busyPollLastEntryContaining { it.message.contains(NON_2xx_USING_MISK_RESPONSE_PATH) }
        } else {
            TestErrorAppender.busyPollLastEntryContaining { it.message.contains(NON_2xx_USING_MISK_RESPONSE_PATH) }
        }

        // All access logs for errors (4xx/5xx) should have the response as metadata
        assertThat(lastResponseLog.message)
            .contains(NON_2xx_USING_MISK_RESPONSE_PATH)
            .contains("status=$statusCode")
        assertThat(lastResponseLog.metadata)
            .contains(
                MapEntry.entry(
                    "http.response.data",
                    """
              {
                "test_parameter": "$statusCode Response test"
              }
                    """.trimIndent(),
                ),
            )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs for gRPC requests have the request data as metadata`() {
        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)
        val expectedResponse = GetGrpcTestResponse(123L, "name", true)

        val call = client.GetGrpcTest()

        val response = call.executeBlocking(request)
        assertThat(response).isEqualTo(expectedResponse)

        val infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains("GetGrpcTest") }

        assertThat(infoResponseLog.message).contains("RESPONSE: POST /com.faire.misk.core.test.TestService/GetGrpcTest")
        assertThat(infoResponseLog.metadata).contains(
            MapEntry.entry(
                "http.request.data",
                """
              {
                "id": 123,
                "name": "name",
                "active": true
              }
                """.trimIndent(),
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `access logs have the request started time`() {
        val now = DateTime(2025, 7, 22, 14, 39, 25, 123, DateTimeZone.UTC)
        clock.setNow(now)

        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)

        val call = client.GetGrpcTest()

        call.executeBlocking(request)

        val infoResponseLog = TestInfoAppender.busyPollLastEntryContaining { it.message.contains("GetGrpcTest") }

        assertThat(infoResponseLog.metadata[LogMetadataKeys.STARTED_AT]).isEqualTo("2025-07-22T14:39:25.123Z")
    }

    private class TestModule : RequestLoggingTestModuleBase() {
        override fun configureOther() {
            install(WebActionModule.create<TestAction>())
            install(WebActionModule.create<TestGrpcAction>())

            install(ActionScopedDeadlineModule)
            install(ExceptionMapperModule.create<ContextCapturingException, ContextCapturingExceptionMapper>())

            multibind<ApplicationInterceptor.Factory>().to<RpcRequestHolderInterceptor.Factory>()
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor(
            private val actionLoggingMetadata: ActionScoped<ActionLoggingMetadata>,
        ) : WebAction {
            @Get(BAD_REQUEST_PATH)
            @Unauthenticated
            fun throwBadRequest(): String {
                throw ApiException.badRequest("This endpoints always throws a bad request")
            }

            @Get(ROBOT_PATH)
            @UserSession(allowedRoles = [UserRole.ALL], useRobotSession = true)
            fun robot(): String {
                return "I'm a bot"
            }

            @Get(SERVER_ERROR_PATH)
            @Unauthenticated
            fun throwServerError(): String {
                // Use a generic exception instead of ApiException.serverError to make sure we can handle all exceptions.
                throw Exception("This endpoint always throws a server error")
            }

            @Get(CONTEXT_CAPTURING_ERROR_PATH)
            @Unauthenticated
            fun throwContextCapturingError(): String {
                throw ContextCapturingException()
            }

            @Post(SERVICE_EXCEPTION_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            @Suppress("EndpointBodyShouldExtendMessage")
            fun throwServiceException(): TestResponse {
                throw TestServiceException(
                    TestServiceException.Type.UNMET_MINIMUM_ORDER_QUANTITY,
                    localizedMessage = LocalizedMessage("test.localized_message_with_placeholder", 10L),
                )
            }

            @Get(LOG_RESPONSE_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            @LogResponse
            fun logResponse(): TestResponse {
                actionLoggingMetadata.getIfInScope()?.putIfAbsent("faire.key", "value")
                return TestResponse(LOG_RESPONSE_PATH)
            }

            @Get(DO_NOT_LOG_RESPONSE_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            fun doNotLogResponse(): TestResponse {
                return TestResponse(DO_NOT_LOG_RESPONSE_PATH)
            }

            @Get(LOG_SENSITIVE_RESPONSE_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            @LogResponse
            fun logSensitiveResponse(): ConverterWithSensitiveFieldsTest = SENSITIVE_PROTO

            @Post(LOG_REQUEST_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            @LogRequest
            fun logRequest(@RequestBody request: TestRequest): TestResponse {
                return TestResponse(request.testParameter)
            }

            @Post(LOG_SENSITIVE_REQUEST_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            @LogRequest
            fun logSensitiveRequest(
                @RequestBody request: ConverterWithSensitiveFieldsTest,
            ): ConverterWithSensitiveFieldsTest = request

            @Post(DO_NOT_LOG_REQUEST_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            @DoNotLogRequest
            fun doNotLogRequest(@RequestBody request: TestRequest): TestResponse {
                return TestResponse(request.testParameter)
            }

            @Post(NO_ANNOTATION_REQUEST_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            fun noAnnotationRequest(@RequestBody request: TestRequest): TestResponse {
                return TestResponse(request.testParameter)
            }

            @Get(NON_2xx_USING_MISK_RESPONSE_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            fun non2xxUsingMiskResponse(
                @QueryParam("statusCode") statusCode: Int = 400,
            ): Response<TestResponse> {
                require(statusCode !in 200..299) { "statusCode should be non-2xx" }
                return Response(TestResponse(testParameter = "$statusCode Response test"), statusCode = statusCode)
            }
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestGrpcAction @Inject constructor() : WebAction, TestServiceGetGrpcTestBlockingServer {
            @Apdex(800)
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            @LogRequest
            override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse =
                GetGrpcTestResponse(
                    id = request.id,
                    name = request.name,
                    active = request.active,
                )
        }
    }

    private fun assertRedactedLoggedBody(loggedBody: String) {
        with(JsonParser.parseString(loggedBody).asJsonObject) {
            assertThat(get("sensitive_camel_case").asString).isEqualTo(SENSITIVE_STRING_MARKER)
            assertThat(get("sensitive_snake_case").asString).isEqualTo(SENSITIVE_STRING_MARKER)
            assertThat(get("non_sensitive").asString).isEqualTo(PUBLIC_VALUE)
            assertThat(get("redacted_string").asString).isEqualTo(REDACTED_STRING_MARKER)
        }
        assertThat(loggedBody)
            .doesNotContain(SENSITIVE_CAMEL_VALUE, SENSITIVE_SNAKE_VALUE, REDACTED_VALUE)
    }
}

private const val ROBOT_PATH = "/robot"
private const val BAD_REQUEST_PATH = "/bad-request-exception"
private const val CONTEXT_CAPTURING_ERROR_PATH = "/context-capturing-error"
private const val SERVER_ERROR_PATH = "/server-error"
private const val SERVICE_EXCEPTION_PATH = "/service-exception"
private const val LOG_RESPONSE_PATH = "/log-response"
private const val DO_NOT_LOG_RESPONSE_PATH = "/do-not-log-response"
private const val LOG_REQUEST_PATH = "/log-request"
private const val DO_NOT_LOG_REQUEST_PATH = "/do-not-log-request"
private const val NO_ANNOTATION_REQUEST_PATH = "/no-annotation-request"
private const val NON_2xx_USING_MISK_RESPONSE_PATH = "/non-200-using-response"
private const val LOG_SENSITIVE_REQUEST_PATH = "/log-sensitive-request"
private const val LOG_SENSITIVE_RESPONSE_PATH = "/log-sensitive-response"

private const val SENSITIVE_CAMEL_VALUE = "secret-sensitive-camel-value"
private const val SENSITIVE_SNAKE_VALUE = "secret-sensitive-snake-value"
private const val PUBLIC_VALUE = "public-non-sensitive-value"
private const val REDACTED_VALUE = "secret-redacted-string-value"
private const val SENSITIVE_STRING_MARKER = "[REDACTED by (indigofair.data.sensitive)]{type:String}"
private const val REDACTED_STRING_MARKER = "[REDACTED by (indigofair.data.redacted)]{type:String}"

private val SENSITIVE_PROTO = ConverterWithSensitiveFieldsTest(
    sensitiveCamelCase = SENSITIVE_CAMEL_VALUE,
    sensitive_snake_case = SENSITIVE_SNAKE_VALUE,
    nonSensitive = PUBLIC_VALUE,
    redactedString = REDACTED_VALUE,
)

@Singleton
private class ExceptionMdcCapture @Inject constructor() {
    private val context = AtomicReference<Map<String, String>>(mapOf())

    fun clear() {
        context.set(mapOf())
    }

    fun get(): Map<String, String> = context.get()

    fun record() {
        context.set(LoggingMdc.saveLoggingContext().contextMap.orEmpty())
    }
}

@Singleton
private class ContextCapturingExceptionMapper @Inject constructor(
    private val exceptionMdcCapture: ExceptionMdcCapture,
) : ExceptionMapper<ContextCapturingException> {
    override fun toResponse(th: ContextCapturingException): Response<ResponseBody> {
        exceptionMdcCapture.record()
        return Response("error".toResponseBody(), statusCode = 500)
    }
}

private class ContextCapturingException : RuntimeException()

internal fun TestEndpointInvoker.invokeJsonGet(path: String) {
    invoke(
        path,
        headers = httpHeadersOf("Accept" to "application/json"),
    )
}

private fun TestEndpointInvoker.invokeProtoGet(path: String) {
    invoke(
        path,
        headers = httpHeadersOf("Accept" to ExtraMediaTypes.APPLICATION_PROTOBUF),
    )
}

private fun TestEndpointInvoker.invokeProtoPost(
    path: String,
): okhttp3.Response {
    return invoke(
        path,
        headers = httpHeadersOf(
            "Accept" to ExtraMediaTypes.APPLICATION_PROTOBUF,
            LOCALE_OVERRIDE_HEADER_NAME to LocaleKey.FRENCH.toLocaleId(),
        ),
        method = "POST",
        requestBody = TestResponse(path).encode().toRequestBody(ExtraMediaTypes.APPLICATION_PROTOBUF.toMediaTypeOrNull()),
    )
}

private class TestServiceException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val debugMessage: String? = null,
) : ServiceException(), TypedServiceException<TestServiceException.Type> {
    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        UNMET_MINIMUM_ORDER_QUANTITY("CartServiceException.UNMET_MINIMUM_ORDER_QUANTITY"),
    }
}
