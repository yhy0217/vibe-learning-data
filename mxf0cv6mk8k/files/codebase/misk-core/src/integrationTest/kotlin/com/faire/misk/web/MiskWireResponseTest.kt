package com.faire.misk.web

import com.faire.core.http.InternalServicesUtils.SERVICE_HEADER
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.NoBatchWarmupWireMessageFilter
import com.faire.core.wire.WireGsonFilterModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.proto.data.TestComplexMessage
import com.squareup.wire.AnyMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import okhttp3.RequestBody as OkHttpRequestBody

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class MiskWireResponseTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var wireMessageFilter: TestWireMessageFilter

    @BeforeEach
    fun setup() {
        wireMessageFilter.reset()
    }

    @Test
    fun `protobuf returned when requested`() {
        val getResponse = endpointInvoker.invokeProtobufGet(PROTO_ACTION)

        assertThat(getResponse.body.contentType().toString()).isEqualTo(MediaTypes.APPLICATION_PROTOBUF)

        assertThat(getResponse.code).isEqualTo(200)

        val postResponse = endpointInvoker.invokeProtobufPost(
            path = PROTO_POST_ACTION,
            requestBody = AnyMessage(typeUrl = PROTO_POST_ACTION)
                .encode()
                .toRequestBody(MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE),
        )

        assertThat(postResponse.body.contentType().toString()).isEqualTo(MediaTypes.APPLICATION_PROTOBUF)

        assertThat(postResponse.code).isEqualTo(200)
    }

    @Test
    fun `json returned when requested`() {
        val response = endpointInvoker.invokeJsonGet(PROTO_ACTION)

        assertThat(response.body.contentType().toString()).isEqualTo(MediaTypes.APPLICATION_JSON)

        assertThat(response.code).isEqualTo(200)
    }

    @Test
    fun `javascript results in error response when requested`() {
        val response = endpointInvoker.invokeJavascriptGet(PROTO_ACTION)

        assertThat(response.body.contentType().toString()).isEqualTo(MediaTypes.TEXT_PLAIN_UTF8)

        assertThat(response.code).isEqualTo(415)
    }

    @Test
    fun `external protobuf requests apply filters`() {
        endpointInvoker.invokeProtobufGet(PROTO_ACTION)

        assertThat(wireMessageFilter.getApplicationCount()).isEqualTo(1)
    }

    @Test
    fun `internal protobuf requests do not apply filters`() {
        endpointInvoker.invokeInternalProtobufGet(PROTO_ACTION)
        endpointInvoker.invokeInternalProtobufGet(EMPTY_ACTION)

        assertThat(wireMessageFilter.getApplicationCount()).isEqualTo(0)
    }

    @Test
    fun `empty non nullable request body returns success`() {
        val response = endpointInvoker.invokeProtobufPost(
            path = PROTO_POST_ACTION,
            requestBody = ByteArray(0).toRequestBody(MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE),
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.bytes()).isEqualTo(TestComplexMessage.ADAPTER.encode(TestComplexMessage()))
    }

    @Test
    fun `empty nullable request body succeeds`() {
        val response = endpointInvoker.invokeProtobufPost(
            path = PROTO_NULLABLE_POST_ACTION,
            requestBody = ByteArray(0).toRequestBody(MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE),
        )

        assertThat(response.code).isEqualTo(200)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(MiskCommonWireFilterModule())
            install(TestMiskCoreModule())

            install(WebActionModule.create<TestAction>())
            install(TestWireFilterModule)

            install(object : WireGsonFilterModule() {
                override fun configureFilters() {
                    bindFilter<TestWireMessageFilter>()
                }
            })
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(PROTO_ACTION)
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            @Unauthenticated
            fun protoAction(): AnyMessage {
                return AnyMessage(typeUrl = PROTO_ACTION)
            }

            @Get(EMPTY_ACTION)
            @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
            @Unauthenticated
            fun emptyProtoAction(): TestComplexMessage {
                return TestComplexMessage()
            }

            @Post(PROTO_POST_ACTION)
            @RequestContentType(MediaTypes.APPLICATION_PROTOBUF)
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            @Unauthenticated
            fun protoPostAction(@RequestBody @Suppress("UnusedParameter") foo: AnyMessage): TestComplexMessage {
                return TestComplexMessage()
            }

            @Post(PROTO_NULLABLE_POST_ACTION)
            @RequestContentType(MediaTypes.APPLICATION_PROTOBUF)
            @ResponseContentType(MediaTypes.APPLICATION_PROTOBUF)
            @Unauthenticated
            fun protoPostNullableAction(@RequestBody foo: AnyMessage?): AnyMessage {
                return foo ?: AnyMessage(typeUrl = PROTO_NULLABLE_POST_ACTION)
            }
        }

        object TestWireFilterModule : KAbstractModule() {
            override fun configure() {
                install(object : WireGsonFilterModule() {
                    override fun configureFilters() {
                        bindFilter<TestWireMessageFilter>()
                    }
                })
            }
        }
    }

    @Singleton
    private class TestWireMessageFilter @Inject constructor() : NoBatchWarmupWireMessageFilter<Any>() {
        private var applicationCounts: Int = 0

        override fun messageTypes(): Set<Class<Any>> = setOf(Any::class.java)

        override fun filter(value: Any): Any {
            applicationCounts = applicationCounts.plus(1)
            return value
        }

        fun getApplicationCount(): Int {
            return applicationCounts
        }

        fun reset() {
            applicationCounts = 0
        }
    }
}

private const val PROTO_ACTION = "/proto-action"
private const val EMPTY_ACTION = "/proto-action-empty"
private const val PROTO_POST_ACTION = "/proto-post-action"
private const val PROTO_NULLABLE_POST_ACTION = "/proto-post-nullable-action"

private fun TestEndpointInvoker.invokeProtobufGet(path: String): Response {
    return invoke(
        path = path,
        headers = httpHeadersOf("Accept" to MediaTypes.APPLICATION_PROTOBUF),
    )
}

private fun TestEndpointInvoker.invokeProtobufPost(path: String, requestBody: OkHttpRequestBody?): Response {
    return invoke(
        path = path,
        method = "POST",
        requestBody = requestBody,
        headers = httpHeadersOf("Accept" to MediaTypes.APPLICATION_PROTOBUF),
    )
}

private fun TestEndpointInvoker.invokeInternalProtobufGet(path: String): Response {
    return invoke(
        path = path,
        headers = httpHeadersOf(
            "Accept" to MediaTypes.APPLICATION_PROTOBUF,
            SERVICE_HEADER to "fake-service",
        ),
    )
}

private fun TestEndpointInvoker.invokeJsonGet(path: String): Response {
    return invoke(
        path = path,
        headers = httpHeadersOf("Accept" to MediaTypes.APPLICATION_JSON),
    )
}

private fun TestEndpointInvoker.invokeJavascriptGet(path: String): Response {
    return invoke(
        path = path,
        headers = httpHeadersOf("Accept" to MediaTypes.APPLICATION_JAVASCRIPT),
    )
}
