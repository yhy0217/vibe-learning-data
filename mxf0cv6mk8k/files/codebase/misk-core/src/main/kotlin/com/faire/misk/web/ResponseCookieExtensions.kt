package com.faire.misk.web

import com.faire.core.requests.ResponseCookie
import org.eclipse.jetty.http.CookieCompliance
import org.eclipse.jetty.http.HttpCookie

/**
 * Formats a [ResponseCookie] as an RFC 6265 `Set-Cookie` header value.
 *
 * Isolates Jetty's `HttpCookie` construction inside `misk-core` so callers stay independent of Jetty 12's change of
 * `HttpCookie` from a class into an interface.
 */
fun ResponseCookie.toSetCookieHeaderValue(): String {
    val jettySameSite = when (sameSite) {
        ResponseCookie.SameSite.NONE -> HttpCookie.SameSite.NONE
        ResponseCookie.SameSite.LAX -> HttpCookie.SameSite.LAX
        ResponseCookie.SameSite.STRICT -> HttpCookie.SameSite.STRICT
        null -> null
    }
    return HttpCookie(
        name,
        value,
        domain,
        path,
        maxAgeSeconds,
        httpOnly,
        secure,
        null,
        1,
        jettySameSite,
    ).getSetCookie(CookieCompliance.RFC6265)
}
