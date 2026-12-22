package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import com.faire.settings.Settings
import com.google.inject.multibindings.OptionalBinder
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator
import misk.web.NetworkInterceptor

/**
 * Installs SSO auth. Only use if your service is configured behind SSO.
 *
 * This module needs to be installed before [com.faire.misk.FaireMiskServiceModule] (or [FaireAuthModule] if you install
 * that manually).
 *
 * Provides support for [SsoUserAccess] annotation.
 */
class SsoAuthModule : KAbstractModule() {
    override fun configure() {
        install(AccessControlInstallOnceModule)

        OptionalBinder.newOptionalBinder(binder(), Settings::class.java)
        multibind<MiskCallerAuthenticator>().to<SsoUserAuthenticator>()

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<SsoUserAccess>(
                capabilities = listOf(SsoUserAuthenticator.CAPABILITY_VERIFIED_INTERNAL_USER),
            ),
        )
        multibind<NetworkInterceptor.Factory>().to<SsoUserAuthorizationInterceptor.Factory>()
    }
}
