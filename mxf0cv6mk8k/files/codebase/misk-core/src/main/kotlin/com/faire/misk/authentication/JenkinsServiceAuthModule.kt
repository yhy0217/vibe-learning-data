package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator

/**
 * Provides Jenkins authorization through annotations.
 */
class JenkinsServiceAuthModule : KAbstractModule() {
    override fun configure() {
        multibind<MiskCallerAuthenticator>().to<JenkinsServiceAuthenticator>()
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<JenkinsAccess>(services = listOf("jenkins")),
        )
    }
}
