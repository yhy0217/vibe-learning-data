package com.faire.misk.web

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.RequestCookie
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestHttpServletRequestResponseProvider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.Action
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.HttpCall
import misk.web.PathPattern
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional
import javax.servlet.http.Cookie
import javax.servlet.http.HttpServletRequest
import javax.servlet.http.HttpServletRequestWrapper

@MiskTest(startService = false)
@TagProductArea(ProductArea.WEBSERVER)
internal class WebActionSeedDataTransformerModuleTest {
    @MiskTestModule
    private val module = Modules.combine(
        WebActionSeedDataTransformerModule,
        ActionScopedRequestInformationModule,
    )

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var actionScopedAction: ActionScopedOptional<Action>

    @Inject
    private lateinit var actionScopedHttpServletRequest: ActionScopedOptional<HttpServletRequest>

    @Inject
    private lateinit var actionScopedRequestInformation: ActionScopedOptional<RequestInformation>

    @Inject
    private lateinit var actionScopedHttpCall: ActionScopedOptional<HttpCall>

    @Inject
    private lateinit var actionScopedPathPattern: ActionScopedOptional<PathPattern>

    @Test
    fun `action-scoped data is available when not provided in initial seed data`() {
        actionScoper.with(mapOf()) {
            assertThat(actionScopedAction.getIfInScope()).isNull()
            assertThat(actionScopedHttpServletRequest.getIfInScope()).isNull()
            assertThat(actionScopedRequestInformation.getIfInScope()).isNull()
            assertThat(actionScopedHttpCall.getIfInScope()).isNull()
            assertThat(actionScopedPathPattern.getIfInScope()).isNull()
        }
    }

    @Test
    fun `seeded HttpServletRequest is exposed as action-scoped RequestInformation`() {
        val provider = TestHttpServletRequestResponseProvider().apply {
            method = "POST"
            currentUrl = "https://www.faire.com/api/v2/orders"
            setQueryString("page=2")
            setHeader("Faire-Client-IP", "203.0.113.42")
            servletRequest.addCookie(Cookie("indigofair_session", "tok_123"))
        }

        actionScoper.with(
            mapOf(seedMapEntry(Optional.of(provider.servletRequest as HttpServletRequest))),
        ) {
            val info = actionScopedRequestInformation.getIfInScope()
            assertThat(info).isNotNull()
            assertThat(info!!.method).isEqualTo("POST")
            assertThat(info.currentUrl.toString()).isEqualTo("https://www.faire.com/api/v2/orders?page=2")
            assertThat(info.rawQueryString).isEqualTo("page=2")
            assertThat(info.ipAddress).isEqualTo("203.0.113.42")
            assertThat(info.getHeader("Faire-Client-IP")).isEqualTo("203.0.113.42")
            assertThat(info.cookies).containsExactly(RequestCookie("indigofair_session", "tok_123"))
        }
    }

    @Test
    fun `seeded HttpServletRequest falls back to remoteAddr when Faire-Client-IP header is absent`() {
        val provider = TestHttpServletRequestResponseProvider().apply {
            currentUrl = "https://www.faire.com/health"
        }

        val requestWithRemoteAddr: HttpServletRequest = object : HttpServletRequestWrapper(provider.servletRequest) {
            override fun getRemoteAddr(): String = "198.51.100.20"
        }
        actionScoper.with(
            mapOf(seedMapEntry(Optional.of(requestWithRemoteAddr))),
        ) {
            assertThat(actionScopedRequestInformation.getIfInScope()?.ipAddress).isEqualTo("198.51.100.20")
        }

        val requestWithBlankRemoteAddr: HttpServletRequest =
            object : HttpServletRequestWrapper(provider.servletRequest) {
                override fun getRemoteAddr(): String = ""
            }
        actionScoper.with(
            mapOf(seedMapEntry(Optional.of(requestWithBlankRemoteAddr))),
        ) {
            assertThat(actionScopedRequestInformation.getIfInScope()?.ipAddress).isNull()
        }
    }
}
