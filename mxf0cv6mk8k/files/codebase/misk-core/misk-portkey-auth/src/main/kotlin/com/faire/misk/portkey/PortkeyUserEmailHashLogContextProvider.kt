package com.faire.misk.portkey

import com.faire.common.ContentDigest
import com.faire.common.DigestVersion
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.mdc.LogContextProvider
import java.util.Optional
import javax.servlet.http.HttpServletRequest

/**
 * Logs a SHA-256 hex digest of the Portkey user's lowercased email next to `calling_principal`, whose raw email the
 * Datadog Agent masks as `[EMAIL REDACTED]`, so per-user log queries and log-based metrics still work.
 */
@Singleton
internal class PortkeyUserEmailHashLogContextProvider @Inject constructor(
    private val portkeyUser: ActionScoped<Optional<PortkeyUser>>,
) : LogContextProvider {
    override fun get(request: HttpServletRequest): String? {
        return portkeyUser.get()
            .map { ContentDigest.hex(it.email.emailAddress, DigestVersion.SHA_256) }
            .orElse(null)
    }
}
