package com.faire.misk.authentication

import com.faire.core.http.InternalServicesUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall

/**
 * A caller authenticator to populate [MiskCaller.service] from linkerd-injected HTTP headers, which in turn comes from
 * the service account name of the calling service (e.g. `backend`, `search`).
 *
 * This is safe because linkerd validates authenticity of the caller service and populates these headers. Note that
 * ingress, despite also meshed, is *NOT* considered an internal service.
 */
@Singleton
class InternalServiceAuthenticator @Inject internal constructor(
    private val currentHttpCall: ActionScoped<HttpCall>,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val httpCall = currentHttpCall.get()
        val service = InternalServicesUtils.getCallingServiceName(httpCall.requestHeaders) ?: return null

        return MiskCaller(
            service = service,
            user = null,
            capabilities = setOf(CAPABILITY_VERIFIED_INTERNAL_SERVICE),
        )
    }

    companion object {
        // TODO(Sean Benoit): This used to be internal. It was made public because of shop-integration not using our
        //  standard auth. Consider making it internal again once shop-integration is using the same auth as other services.
        const val CAPABILITY_VERIFIED_INTERNAL_SERVICE = "mesh-verified-service"
    }
}
