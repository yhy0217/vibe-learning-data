package com.faire.misk.authentication

import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.IdentitySource
import okhttp3.Headers

internal data class SsoResolvedIdentity(
    val user: String?,
    val source: IdentitySource,
)

internal object SsoUserIdentityResolver {
    fun resolve(
        requestHeaders: Headers,
        trustedTokenUser: String?,
        tokenIdentityEnabled: Boolean,
    ): SsoResolvedIdentity {
        if (tokenIdentityEnabled && trustedTokenUser != null) {
            return SsoResolvedIdentity(user = trustedTokenUser, source = IdentitySource.TOKEN)
        }

        val headerUser = requestHeaders[SsoUserAuthenticator.EMAIL_HEADER]?.substringBefore("@")
            ?: requestHeaders[SsoUserAuthenticator.USER_HEADER]
            ?: return SsoResolvedIdentity(user = null, source = IdentitySource.NONE)
        return SsoResolvedIdentity(user = headerUser, source = IdentitySource.HEADER_FALLBACK)
    }
}
