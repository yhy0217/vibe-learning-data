package com.faire.misk.sessions

import com.faire.common.RedactedString
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.RequestCookie
import com.faire.core.requests.ResponseCookie
import com.faire.core.session.FaireCookieService
import com.faire.core.session.RequestInformation
import com.faire.core.session.RequestInformationBuilder
import com.faire.core.session.SessionData.Companion.WEB_REQUEST_SESSION_HEADER
import com.faire.core.session.SessionData.Companion.WEB_SESSION_STAGING_ONLY_COOKIE_NAME
import com.faire.core.session.SessionData.Companion.WEB_SESSION_STAGING_ONLY_EXPIRATION_COOKIE_NAME
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import misk.web.FakeHttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SESSION_TOKEN = "token"
private const val OTHER_TOKEN = "other"

@TagProductArea(ProductArea.SECURITY)
internal class RealMiskAuthenticationTokenSetterServiceTest {
    private val faireCookieService = mockk<FaireCookieService> {
        every { createCookie(any(), any(), any(), any()) } answers {
            ResponseCookie(name = firstArg(), value = secondArg())
        }
        every { createFaireDevCookie(any()) } answers {
            ResponseCookie(name = WEB_SESSION_STAGING_ONLY_COOKIE_NAME, value = firstArg())
        }
        every { isFaireCookieExpired(WEB_SESSION_STAGING_ONLY_EXPIRATION_COOKIE_NAME) } returns false
    }
    private val httpCall = FakeHttpCall()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val service = RealMiskAuthenticationTokenSetterService(
        faireCookieService = faireCookieService,
        actionScopedRequestInformation = actionScopedRequestInformation,
        httpCall = ActionScoped.of(httpCall),
    )

    @Test
    fun `does not reset the session when the first session header value matches the token`() {
        givenRequest(sessionHeaderValues = listOf(SESSION_TOKEN, OTHER_TOKEN))

        service.maybeSetAuthenticationParameter(RedactedString(SESSION_TOKEN))

        assertThat(httpCall.responseHeaders.toList()).isEmpty()
    }

    @Test
    fun `resets the session when only a later session header value matches the token`() {
        givenRequest(sessionHeaderValues = listOf(OTHER_TOKEN, SESSION_TOKEN))

        service.maybeSetAuthenticationParameter(RedactedString(SESSION_TOKEN))

        assertThat(httpCall.responseHeaders.toList()).containsExactly(
            "Set-Cookie" to "indigofair_session=$SESSION_TOKEN",
            WEB_REQUEST_SESSION_HEADER to SESSION_TOKEN,
        )
    }

    @Test
    fun `sets Set-Cookie for session and dev cookies while preserving existing non-session Set-Cookie headers`() {
        httpCall.addResponseHeaders(
            Headers.headersOf(
                "Set-Cookie",
                "indigofair_session=$OTHER_TOKEN",
                "Set-Cookie",
                "other_cookie=preserved",
            ),
        )
        givenRequest(
            cookies = listOf(RequestCookie(name = WEB_SESSION_STAGING_ONLY_COOKIE_NAME, value = OTHER_TOKEN)),
        )

        service.maybeSetAuthenticationParameter(RedactedString(SESSION_TOKEN))

        assertThat(httpCall.responseHeaders.toList()).containsExactly(
            "Set-Cookie" to "indigofair_session=$SESSION_TOKEN",
            "Set-Cookie" to "other_cookie=preserved",
            WEB_REQUEST_SESSION_HEADER to SESSION_TOKEN,
            "Set-Cookie" to "faire_dev_cookie=$SESSION_TOKEN",
        )
    }

    private fun givenRequest(
        sessionHeaderValues: List<String> = listOf(),
        cookies: List<RequestCookie> = listOf(),
    ) {
        val rawHeaders = if (sessionHeaderValues.isEmpty()) {
            mapOf()
        } else {
            mapOf(WEB_REQUEST_SESSION_HEADER.lowercase() to sessionHeaderValues)
        }
        every { actionScopedRequestInformation.getIfInScope() } returns RequestInformationBuilder.fromRawRequest(
            method = "GET",
            rawRequestUrl = "https://www.faire.com/",
            headers = rawHeaders,
            cookies = cookies,
        )
    }
}
