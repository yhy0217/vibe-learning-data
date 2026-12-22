package com.faire.misk.authentication

import com.faire.core.session.ExternalServiceSessionManager
import com.google.common.base.Joiner
import jakarta.inject.Inject
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall
import okhttp3.Headers
import java.util.TreeMap

/**
 * Creates a new [MiskCaller] instance for the current external service, if one has been detected and saved by
 * [ExternalServiceInterceptor].
 */
internal class ExternalServiceAuthenticator @Inject constructor(
    private val externalServiceSessionManager: ExternalServiceSessionManager,
    private val actionScopedHttpCall: ActionScoped<HttpCall>,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val httpCall = actionScopedHttpCall.get()
        val requestHeaders = getHeaders(httpCall.requestHeaders)

        val externalServiceSessionData = externalServiceSessionManager.find(requestHeaders) ?: return null

        return MiskCaller(
            service = externalServiceSessionData.externalServiceName.name,
            user = null,
            capabilities = setOf(),
        )
    }

    private fun getHeaders(requestHeaders: Headers): Map<String, String> {
        val headers = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)

        for (headerName in requestHeaders.names()) {
            val headerValues = requestHeaders.values(headerName)
            headers[headerName] = Joiner.on(',').join(headerValues)
        }

        return headers
    }
}
