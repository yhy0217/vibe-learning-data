package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator

/**
 * Provides GitHub Actions authorization through annotations.
 */
class GithubActionsServiceAuthModule : KAbstractModule() {
    override fun configure() {
        multibind<MiskCallerAuthenticator>().to<GithubActionsServiceAuthenticator>()
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<GithubActionAccess>(services = listOf("github-actions")),
        )
    }
}
