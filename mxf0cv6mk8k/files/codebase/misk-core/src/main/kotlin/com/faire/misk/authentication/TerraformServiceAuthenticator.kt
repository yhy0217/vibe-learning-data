package com.faire.misk.authentication

import com.faire.common.SecureComparator
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.webserver.ExtraHttpHeaders
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall

/**
 * A caller authenticator to authenticate the requests sent by Terraform by
 * comparing the secret passed in the header under the key
 * X-TERRAFORM-FAIRE-SECRET with the config key at TERRAFORM_SHARED_SECRET
 */
@Singleton
class TerraformServiceAuthenticator @Inject internal constructor(
    private val currentHttpCall: ActionScoped<HttpCall>,
    private val secretConfigVars: SecretConfigVars,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val httpCall = currentHttpCall.get()
        val secret = httpCall.requestHeaders[ExtraHttpHeaders.TERRAFORM_FAIRE_SECRET] ?: ""
        val sharedSecret = secretConfigVars.getSecretWithFallback(
            TerraformServiceSecretConfigKey.TERRAFORM_SHARED_SECRET,
            TerraformServiceConfigKey.TERRAFORM_SHARED_SECRET,
        ).unsafelyDecode()
        return if (sharedSecret.isNotBlank() && SecureComparator.secureCompare(sharedSecret, secret)) {
            MiskCaller(
                service = "terraform",
                user = null,
                capabilities = setOf(),
            )
        } else {
            null
        }
    }
}
