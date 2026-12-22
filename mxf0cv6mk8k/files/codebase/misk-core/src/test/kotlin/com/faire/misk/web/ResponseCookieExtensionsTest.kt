package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.ResponseCookie
import com.faire.core.requests.ResponseCookie.SameSite
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.http.CookieCompliance
import org.eclipse.jetty.http.HttpCookie
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SESSIONS)
internal class ResponseCookieExtensionsTest {
    @Test
    fun `matches Jetty RFC6265 Set-Cookie for httpOnly Lax session cookie`() {
        val responseCookie = ResponseCookie(
            name = "indigofair_session",
            value = "tok_123",
            domain = ".faire.com",
            path = "/",
            maxAgeSeconds = 3600L,
            secure = true,
            httpOnly = true,
            sameSite = SameSite.LAX,
        )
        val expected = HttpCookie(
            "indigofair_session",
            "tok_123",
            ".faire.com",
            "/",
            3600L,
            true,
            true,
            null,
            1,
            HttpCookie.SameSite.LAX,
        ).getSetCookie(CookieCompliance.RFC6265)

        assertThat(responseCookie.toSetCookieHeaderValue()).isEqualTo(expected)
    }

    @Test
    fun `matches Jetty RFC6265 Set-Cookie for SameSite None cookie`() {
        val responseCookie = ResponseCookie(
            name = "faire_dev_cookie",
            value = "dev_456",
            domain = "",
            path = "/",
            maxAgeSeconds = 86400L,
            secure = true,
            httpOnly = false,
            sameSite = SameSite.NONE,
        )
        val expected = HttpCookie(
            "faire_dev_cookie",
            "dev_456",
            "",
            "/",
            86400L,
            false,
            true,
            null,
            1,
            HttpCookie.SameSite.NONE,
        ).getSetCookie(CookieCompliance.RFC6265)

        assertThat(responseCookie.toSetCookieHeaderValue()).isEqualTo(expected)
    }
}
