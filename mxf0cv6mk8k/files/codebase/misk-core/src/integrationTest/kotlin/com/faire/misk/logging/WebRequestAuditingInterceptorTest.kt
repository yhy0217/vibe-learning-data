package com.faire.misk.logging

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestEndpointInvoker
import com.faire.proto.data.TestRequest
import com.faire.proto.data.TestResponse
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.webserver.MetadataLoggerAuditor
import com.faire.webserver.VerifyTypesAuditorFactory
import com.faire.webserver.WebRequestAuditOrchestratorModule
import com.faire.webserver.WebRequestAuditorModule
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.NetworkInterceptor
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class WebRequestAuditingInterceptorTest {

    @MiskTestModule
    private val module = TestModule

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    @field:Named("verifyFactory")
    private lateinit var verifyTypesAuditorFactory: VerifyTypesAuditorFactory

    @Test
    fun `adding to logging metadata causes data to be logged`() {
        endpointInvoker.invokeJsonPost(THROW_ERROR_PATH)
        val lastWarningResponseLog = TestErrorAppender.removeLastMessageContaining {
            it.message.contains("RESPONSE: POST $THROW_ERROR_PATH")
        }

        assertThat(lastWarningResponseLog!!.metadata)
            .containsEntry(MetadataLoggerAuditor.METADATA_KEY, TestRequest(THROW_ERROR_PATH))
            .containsEntry(MetadataLoggerAuditor.METADATA_KEY_STATUS_CODE, HttpURLConnection.HTTP_INTERNAL_ERROR)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `successful requests pass the response status code to auditors`() {
        endpointInvoker.invokeJsonPost(SUCCESS_PATH)
        val responseLog = TestInfoAppender.busyPollLastEntryContaining {
            it.message.contains("RESPONSE: POST $SUCCESS_PATH")
        }

        assertThat(responseLog.metadata)
            .containsEntry(MetadataLoggerAuditor.METADATA_KEY, TestRequest(testParameter = SUCCESS_PATH))
            .containsEntry(MetadataLoggerAuditor.METADATA_KEY_STATUS_CODE, HttpURLConnection.HTTP_OK)
    }

    @Test
    fun `verify types are correctly populated`() {
        // calling this calls [VerifyTypesAuditor] which verifies the types are correct
        endpointInvoker.invokeJsonPost("/verify-types/token")

        assertThat(verifyTypesAuditorFactory.takeVerifiedContexts()).hasSize(1)
    }

    private data object TestModule : RequestLoggingTestModuleBase() {
        override fun configureOther() {
            install(WebActionModule.create<TestAction>())

            multibind<NetworkInterceptor.Factory>().to<WebRequestAuditingInterceptor.Factory>()
            install(WebRequestAuditOrchestratorModule)

            install(object : WebRequestAuditorModule() {
                override fun configureAuditors() {
                    val verifyTypesAuditorFactory = VerifyTypesAuditorFactory(
                        expectedRequestBodyType = TestRequest::class,
                        expectedResponseBodyType = TestResponse::class,
                        expectedAnnotations = setOf(Unauthenticated::class),
                    )
                    bind<VerifyTypesAuditorFactory>().annotatedWith(Named("verifyFactory")).toInstance(verifyTypesAuditorFactory)

                    bindAuditors {
                        to<MetadataLoggerAuditor.Factory>()
                        toInstance(verifyTypesAuditorFactory)
                    }
                }
            })
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Post(THROW_ERROR_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            @MetadataLoggerAuditor.AddTestMetadata
            fun throwError(@Suppress("UnusedParameter") @RequestBody request: TestRequest): TestResponse {
                error("EXPECTED ERROR")
            }

            @Post(SUCCESS_PATH)
            @Unauthenticated
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            @MetadataLoggerAuditor.AddTestMetadata
            fun succeed(@RequestBody request: TestRequest): TestResponse {
                return TestResponse(testParameter = request.testParameter)
            }

            @Post(VERIFY_TYPES_PATH)
            @Unauthenticated
            @RequestContentType(MediaTypes.APPLICATION_JSON)
            @ResponseContentType(MediaTypes.APPLICATION_JSON)
            @VerifyTypesAuditorFactory.VerifyTypes
            fun verifyTypes(
                @PathParam("token") token: String,
                @RequestBody request: TestRequest,
            ): TestResponse {
                return TestResponse(request.testParameter ?: token)
            }
        }
    }
}

private const val THROW_ERROR_PATH = "/log-warning"
private const val SUCCESS_PATH = "/succeed"
private const val VERIFY_TYPES_PATH = "/verify-types/{token}"
