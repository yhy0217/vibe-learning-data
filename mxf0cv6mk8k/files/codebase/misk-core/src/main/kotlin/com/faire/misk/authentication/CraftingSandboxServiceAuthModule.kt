package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator

/**
 * Provides Crafting Sandbox authorization through annotations.
 */
class CraftingSandboxServiceAuthModule : KAbstractModule() {
    override fun configure() {
        multibind<MiskCallerAuthenticator>().to<CraftingSandboxServiceAuthenticator>()
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<CraftingSandboxAccess>(services = listOf("crafting-sandbox")),
        )
    }
}
