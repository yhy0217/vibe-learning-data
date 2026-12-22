package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ExternalServiceName
import com.faire.core.session.ExternalServiceSession
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator
import misk.web.NetworkInterceptor

/**
 * Provides external service auth for endpoints annotated with [ExternalServiceSession]
 * (e.g. shared-secret webhooks).
 *
 * This module, as any other module that contributes a [MiskCallerAuthenticator], must be installed
 * BEFORE [FaireMiskServiceModule] (and any other module that installs [InternalFallbackAuthenticator]),
 * because that fallback always returns a non-null [MiskCaller] and terminates the authenticator chain
 * before [ExternalServiceAuthenticator] gets a chance to run.
 */
class ExternalServiceAuthModule : KAbstractModule() {
    override fun configure() {
        multibind<MiskCallerAuthenticator>().to<ExternalServiceAuthenticator>()
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<ExternalServiceSession>(services = ExternalServiceName.entries.map { it.name }),
        )
        multibind<NetworkInterceptor.Factory>().to<ExternalServiceInterceptor.Factory>()
    }
}
