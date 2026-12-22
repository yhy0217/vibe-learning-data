package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.useragent.UserAgent
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import okhttp3.Headers
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class HeaderValidatorInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `unsafe header should throw 400 error`() {
        val response = endpointInvoker.invoke(
            path = DEFAULT_PATH,
            nonAsciiHeaders = Headers.Builder().addUnsafeNonAscii("host-a", INVALID_HEADER).build(),
        )

        assertUnsafeHeader(response, "host-a")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `unsafe x-forwarded-path should send back 400 error`() {
        val response = endpointInvoker.invoke(
            path = DEFAULT_PATH,
            nonAsciiHeaders = Headers.Builder()
                .addUnsafeNonAscii("x-forwarded-path", INVALID_X_FORWARDED_PATH_HEADER)
                .build(),
        )

        assertUnsafeHeader(response, "x-forwarded-path")
    }

    @Test
    fun `safe user agent should not throw 400 error`() {
        val response = endpointInvoker.invoke(
            path = DEFAULT_PATH,
            nonAsciiHeaders = Headers.Builder().addUnsafeNonAscii("valid-header", VALID_HEADER).build(),
        )

        assertSafeHeader(response)
    }

    @Test
    fun `unsafe user agent should not send back 400 error`() {
        actionScopedRequestInformationProvider.get() // initialize test action scope request information provider
        val response = actionScopedRequestInformationProvider.withRequestInformationOverride(
            userAgent = UserAgent.from(VALID_HEADER),
        ) {
            endpointInvoker.invoke(
                path = DEFAULT_PATH,
                nonAsciiHeaders = Headers.Builder().addUnsafeNonAscii("valid-header", VALID_HEADER).build(),
            )
        }

        assertSafeHeader(response)
    }

    private fun assertSafeHeader(response: Response) {
        assertThat(
            TestWarningAppender.removeLastMessageContaining(
                "Invalid header in HTTP request: host contains non-ASCII characters",
            ),
        ).isNull()

        assertThat(response.code).isEqualTo(200)
        assertThat(response.message).isEqualTo("OK")
    }

    private fun assertUnsafeHeader(response: Response, headerName: String) {
        assertThat(
            TestWarningAppender.removeLastMessageContaining(
                "Invalid header in HTTP request: $headerName contains non-ASCII characters",
            ),
        ).isNotNull()

        assertThat(response.code).isEqualTo(400)
        assertThat(response.message).isEqualTo("Bad Request")
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            multibind<NetworkInterceptor.Factory>().to<HeaderValidatorInterceptor.Factory>()
            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(DEFAULT_PATH)
            @Unauthenticated
            fun test(): String = "Hello world"
        }
    }
}

private const val INVALID_HEADER = "À§À¢%2527%2522"
private const val INVALID_X_FORWARDED_PATH_HEADER = "/fr-lu/discover/canapÃ© en velours"
private const val VALID_HEADER = "Mozilla/5.0 (compatible; MSIE 10.0; Windows NT 6.2; Trident/6.0)"
private const val DEFAULT_PATH = "/api/developer"
