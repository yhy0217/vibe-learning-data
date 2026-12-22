package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator

/**
 * Provides Terraform authorization through annotations.
 */
class TerraformServiceAuthModule : KAbstractModule() {
    override fun configure() {
        multibind<MiskCallerAuthenticator>().to<TerraformServiceAuthenticator>()
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<TerraformAccess>(services = listOf("terraform")),
        )
    }
}
