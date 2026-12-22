package com.faire.misk.web

import com.faire.core.http.httpHeadersOf
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.requests.RequestCookie
import com.faire.core.session.RequestInformation
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PATH_INSPECT_REQUEST_INFO = "/test/request-information"

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class MiskRequestInformationHttpTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var action: InspectRequestInformationAction

    @Test
    fun `populates RequestInformation cookies, client IP, and userAgent over HTTP`() {
        val response = endpointInvoker.invoke(
            path = PATH_INSPECT_REQUEST_INFO,
            queries = mapOf("page" to "2"),
            headers = httpHeadersOf(
                "Cookie" to "indigofair_session=tok_123; client_width=390",
                "Faire-Client-IP" to "203.0.113.42",
                "User-Agent" to "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)",
            ),
        )

        assertThat(response.code).isEqualTo(200)
        val info = checkNotNull(action.capturedRequestInformation)
        assertThat(info.method).isEqualTo("GET")
        assertThat(info.rawQueryString).isEqualTo("page=2")
        assertThat(info.ipAddress).isEqualTo("203.0.113.42")
        assertThat(info.userAgent?.value).isEqualTo("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)")
        assertThat(info.cookies).containsExactly(
            RequestCookie("indigofair_session", "tok_123"),
            RequestCookie("client_width", "390"),
        )
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<InspectRequestInformationAction>())
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class InspectRequestInformationAction @Inject constructor(
        private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    ) : WebAction {
        @Volatile
        var capturedRequestInformation: RequestInformation? = null

        @Get(PATH_INSPECT_REQUEST_INFO)
        @Unauthenticated
        @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
        fun inspect(): String {
            capturedRequestInformation = actionScopedRequestInformation.getIfInScope()
            return "ok"
        }
    }
}
