
package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.NoSession
import com.faire.core.session.UserSession
import misk.security.authz.AccessAnnotationEntry
import misk.web.NetworkInterceptor

/**
 * Installs external and internal auth functionality. The following annotations for actions are provided:
 *
 * For internal service auth:
 *   Use `@Authenticated(services=...)` for internal service auth, [AnyServiceAccess] to allow any internal service, or
 *   [BackendAccess] to allow backend-web and backend-worker.
 *
 * For external user auth:
 *   Use [UserSession] with desired roles.
 *
 * This must be installed
 *   * after any other call authenticator (e.g. [SsoAuthModule]) as it always terminates the authenticator chain.
 *
 * @see SsoAuthModule
 */
class FaireAuthModule : KAbstractModule() {
    override fun configure() {
        install(InternalServiceAuthModule())

        // This is bound with no auth requirements. Auth is actually done in the user session filter.
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<UserSession>(
                allowAnyUser = true,
                allowAnyService = true,
            ),
        )
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<NoSession>(
                allowAnyService = true,
                allowAnyUser = true,
            ),
        )
        multibind<NetworkInterceptor.Factory>().to<ServiceAccountSessionAuthorizationInterceptor.Factory>()
        multibind<NetworkInterceptor.Factory>().to<UserSessionAuthorizationInterceptor.Factory>()
        multibind<NetworkInterceptor.Factory>().to<SessionServiceAllowlistShadowInterceptor.Factory>()
    }
}
