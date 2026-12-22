package com.faire.misk.authentication

import jakarta.inject.Inject
import misk.MiskCaller
import misk.security.authz.MiskCallerAuthenticator

/**
 * A caller authenticator that *always* populates a fake [MiskCaller.service].
 *
 * HACK: This is a dirty hack to ensure we always have a [MiskCaller] so [misk.security.authz.AccessControlModule]
 * wouldn't reject the request due to missing [MiskCaller] when handling [com.faire.core.session.UserSession]
 * annotated endpoints. It is safe to do because
 * 1. It won't be treated as a real user call (the actual auth happens in [UserSessionAuthorizationInterceptor]).
 * 2. It won't be treated as a service call ([AnyServiceAccess] requires
 * [InternalServiceAuthenticator.CAPABILITY_VERIFIED_INTERNAL_SERVICE]).
 *
 * This is a separate module so that [InternalServiceAuthenticator] can be used without terminating the auth chain (e.g.
 * in shop-integration).
 *
 * TODO: refactor the whole auth logic so we don't rely on [MiskCaller].
 */
internal class InternalFallbackAuthenticator @Inject constructor() : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller = MiskCaller(service = INGRESS_SERVICE)
}

// This must be a non-existent service name to avoid confusion.
private const val INGRESS_SERVICE = "_ingress"
