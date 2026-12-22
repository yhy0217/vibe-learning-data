package com.faire.misk.authentication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.IdentitySource
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TOKEN_USER = "jane.doe"
private const val HEADER_EMAIL = "john.roe@faire.com"
private const val HEADER_EMAIL_USER = "john.roe"
private const val HEADER_USER = "header-user"

@TagProductArea(ProductArea.AUTH)
internal class SsoUserIdentityResolverTest {
    @Test
    fun `uses the token user over a different forwarded email`() {
        val identity = resolve(
            headers = headers(email = HEADER_EMAIL, user = HEADER_USER),
            trustedTokenUser = TOKEN_USER,
        )

        assertThat(identity).isEqualTo(SsoResolvedIdentity(user = TOKEN_USER, source = IdentitySource.TOKEN))
    }

    @Test
    fun `uses the token user when no forwarded headers are present`() {
        val identity = resolve(headers = headers(), trustedTokenUser = TOKEN_USER)

        assertThat(identity).isEqualTo(SsoResolvedIdentity(user = TOKEN_USER, source = IdentitySource.TOKEN))
    }

    @Test
    fun `falls back to the forwarded email before the at sign without a trusted token`() {
        val identity = resolve(headers = headers(email = HEADER_EMAIL, user = HEADER_USER), trustedTokenUser = null)

        assertThat(identity).isEqualTo(
            SsoResolvedIdentity(user = HEADER_EMAIL_USER, source = IdentitySource.HEADER_FALLBACK),
        )
    }

    @Test
    fun `falls back to the forwarded user when there is no forwarded email`() {
        val identity = resolve(headers = headers(user = HEADER_USER), trustedTokenUser = null)

        assertThat(identity).isEqualTo(
            SsoResolvedIdentity(user = HEADER_USER, source = IdentitySource.HEADER_FALLBACK),
        )
    }

    @Test
    fun `ignores the token user when token identity is disabled`() {
        val identity = resolve(
            headers = headers(email = HEADER_EMAIL),
            trustedTokenUser = TOKEN_USER,
            tokenIdentityEnabled = false,
        )

        assertThat(identity).isEqualTo(
            SsoResolvedIdentity(user = HEADER_EMAIL_USER, source = IdentitySource.HEADER_FALLBACK),
        )
    }

    @Test
    fun `resolves no identity when token identity is disabled and no headers are present`() {
        val identity = resolve(headers = headers(), trustedTokenUser = TOKEN_USER, tokenIdentityEnabled = false)

        assertThat(identity).isEqualTo(SsoResolvedIdentity(user = null, source = IdentitySource.NONE))
    }

    @Test
    fun `resolves no identity without a trusted token or headers`() {
        val identity = resolve(headers = headers(), trustedTokenUser = null)

        assertThat(identity).isEqualTo(SsoResolvedIdentity(user = null, source = IdentitySource.NONE))
    }

    private fun resolve(
        headers: Headers,
        trustedTokenUser: String?,
        tokenIdentityEnabled: Boolean = true,
    ): SsoResolvedIdentity = SsoUserIdentityResolver.resolve(
        requestHeaders = headers,
        trustedTokenUser = trustedTokenUser,
        tokenIdentityEnabled = tokenIdentityEnabled,
    )

    private fun headers(email: String? = null, user: String? = null): Headers {
        val builder = Headers.Builder()
        if (email != null) {
            builder.add(SsoUserAuthenticator.EMAIL_HEADER, email)
        }
        if (user != null) {
            builder.add(SsoUserAuthenticator.USER_HEADER, user)
        }
        return builder.build()
    }
}
