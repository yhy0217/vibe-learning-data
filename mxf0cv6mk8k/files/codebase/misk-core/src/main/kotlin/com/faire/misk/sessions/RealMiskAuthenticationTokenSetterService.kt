package com.faire.misk.sessions

import com.faire.common.RedactedString
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.requests.RequestCookie
import com.faire.core.session.AuthenticationTokenSetterService
import com.faire.core.session.FaireCookieFinder
import com.faire.core.session.FaireCookieService
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionData.Companion.WEB_REQUEST_SESSION_HEADER
import com.faire.core.session.SessionData.Companion.WEB_SESSION_COOKIE_NAME
import com.faire.core.session.SessionData.Companion.WEB_SESSION_STAGING_ONLY_EXPIRATION_COOKIE_NAME
import com.faire.core.session.getFirstOrNull
import com.faire.misk.web.toSetCookieHeaderValue
import com.google.common.net.HttpHeaders
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.HttpCall
import okhttp3.Headers

@Singleton
internal class RealMiskAuthenticationTokenSetterService @Inject internal constructor(
    private val faireCookieService: FaireCookieService,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val httpCall: ActionScoped<HttpCall>,
) : AuthenticationTokenSetterService {

    override fun maybeSetAuthenticationParameter(authenticationToken: RedactedString?) {
        val requestInformation = actionScopedRequestInformation.getIfInScope() ?: return

        if (authenticationParameterChanged(
                requestInformation.cookies,
                requestInformation.headers,
                authenticationToken,
            )
        ) {
            setUserSessionResponseCookies(authenticationToken)
        }
    }

    private fun authenticationParameterChanged(
        requestCookies: List<RequestCookie>,
        requestHeaders: Headers,
        newAuthenticationToken: RedactedString?,
    ): Boolean {
        val sessionAccessTokenHeader = requestHeaders.getFirstOrNull(WEB_REQUEST_SESSION_HEADER)
        val sessionCookie = FaireCookieFinder.findSessionCookieValue(requestCookies)

        if (sessionAccessTokenHeader == null && sessionCookie == null) {
            return true
        } else if (sessionCookie != null && newAuthenticationToken?.secureCompare(sessionCookie) == false) {
            return true
        } else if (sessionAccessTokenHeader != null &&
            newAuthenticationToken?.secureCompare(sessionAccessTokenHeader) == false
        ) {
            return true
        }
        return false
    }

    private fun setUserSessionResponseCookies(
        value: RedactedString?,
    ) {
        if (value != null) {
            val cookie = faireCookieService.createCookie(
                name = WEB_SESSION_COOKIE_NAME,
                value = value.unsafelyDecode(),
                maxAge = SessionData.WEB_SESSION_COOKIE_MAX_AGE,
            )

            setOrAddSessionCookie(cookie.toSetCookieHeaderValue())
            httpCall.get().setResponseHeader(WEB_REQUEST_SESSION_HEADER, value.unsafelyDecode())

            // Update `faire_dev_cookie` if it exists and has not expired
            val cookies = actionScopedRequestInformation.getIfInScope()?.cookies
            val devCookie = cookies?.let { FaireCookieFinder.findDevSessionCookieValue(it) }
            if (
                devCookie != null
                && !faireCookieService.isFaireCookieExpired(WEB_SESSION_STAGING_ONLY_EXPIRATION_COOKIE_NAME)
            ) {
                val newDevCookie = faireCookieService.createFaireDevCookie(value.unsafelyDecode())
                httpCall.get().addResponseHeaders(
                    Headers.headersOf(HttpHeaders.SET_COOKIE, newDevCookie.toSetCookieHeaderValue()),
                )
            }
        }
    }

    /**
     * HttpCall only implements "add" and "set" for headers, referenced by header name. For headers that can be
     * repeated, such as Set-Cookie, there is no way to reference a specific instance of a header. This method
     * works around by clearing and resetting all the existing set cookie headers.
     */
    private fun setOrAddSessionCookie(cookieString: String) {
        val existingNonSessionSetCookies = httpCall.get().responseHeaders.asSequence()
            .filter { (headerName, _) -> headerName == HttpHeaders.SET_COOKIE }
            .map { (_, headerValue) -> headerValue }
            // cookie values are in expected in format of "cookie_name=some_payload"
            .filterNot { it.startsWith("$WEB_SESSION_COOKIE_NAME=", ignoreCase = true) }
            .toList()

        // this will write the new cookie value and should? remove any other SET_COOKIE headers
        httpCall.get().setResponseHeader(HttpHeaders.SET_COOKIE, cookieString)

        if (existingNonSessionSetCookies.isNotEmpty()) {
            // re-add existing SET_COOKIE headers for other, non-session, cookies
            httpCall.get().addResponseHeaders(
                headers = Headers.headersOf(
                    namesAndValues = existingNonSessionSetCookies
                        .flatMap { listOf(HttpHeaders.SET_COOKIE, it) }
                        .toTypedArray(),
                ),
            )
        }
    }
}
