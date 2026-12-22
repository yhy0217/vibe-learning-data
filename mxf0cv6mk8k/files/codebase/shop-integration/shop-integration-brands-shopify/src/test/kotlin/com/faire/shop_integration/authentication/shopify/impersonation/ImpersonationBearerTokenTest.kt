package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import misk.web.FakeHttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TOKEN = "eyJhbGciOiJIUzI1NiJ9.payload.signature"

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ImpersonationBearerTokenTest {
    @Test
    fun `reads the token out of a Bearer authorization header`() {
        assertThat(ImpersonationBearerToken.readBearerToken(callWithAuthorization("Bearer $TOKEN"))).isEqualTo(TOKEN)
    }

    @Test
    fun `returns null when there is no authorization header`() {
        val httpCall = FakeHttpCall(
            requestHeaders = Headers.Builder().add("Content-Type", "application/json").build(),
        )

        assertThat(ImpersonationBearerToken.readBearerToken(httpCall)).isNull()
    }

    @Test
    fun `reads the token when the header name arrives lower cased`() {
        val httpCall = FakeHttpCall(
            requestHeaders = Headers.Builder().add("authorization", "Bearer $TOKEN").build(),
        )

        assertThat(ImpersonationBearerToken.readBearerToken(httpCall)).isEqualTo(TOKEN)
    }

    @Test
    fun `strips the whitespace surrounding the token`() {
        assertThat(ImpersonationBearerToken.readBearerToken(callWithAuthorization("Bearer   $TOKEN  "))).isEqualTo(TOKEN)
    }

    @Test
    fun `returns the header value unchanged when it carries no Bearer prefix`() {
        assertThat(ImpersonationBearerToken.readBearerToken(callWithAuthorization(TOKEN))).isEqualTo(TOKEN)
    }

    @Test
    fun `does not strip a lower cased bearer prefix`() {
        assertThat(ImpersonationBearerToken.readBearerToken(callWithAuthorization("bearer $TOKEN"))).isEqualTo("bearer $TOKEN")
    }

    @Test
    fun `returns null when the header is nothing but the Bearer prefix`() {
        assertThat(ImpersonationBearerToken.readBearerToken(callWithAuthorization("Bearer"))).isNull()
    }

    @Test
    fun `returns null when only whitespace follows the Bearer prefix`() {
        assertThat(ImpersonationBearerToken.readBearerToken(callWithAuthorization("Bearer   "))).isNull()
    }

    @Test
    fun `returns null when the header value is empty`() {
        assertThat(ImpersonationBearerToken.readBearerToken(callWithAuthorization(""))).isNull()
    }

    private fun callWithAuthorization(headerValue: String): FakeHttpCall {
        return FakeHttpCall(
            requestHeaders = Headers.Builder().add("Authorization", headerValue).build(),
        )
    }
}
