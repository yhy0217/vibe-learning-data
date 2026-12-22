package com.faire.misk.authentication

import com.faire.secret_config_vars.SecretConfigVars
import com.faire.webserver.ExtraHttpHeaders
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall

/**
 * A caller authenticator to authenticate the requests sent by Crafting Sandboxes by
 * comparing the secret passed in the header under the key
 * X-CRAFTING-SANDBOX-FAIRE-SECRET with the config key at CRAFTING_SANDBOX_SHARED_SECRET
 */
@Singleton
class CraftingSandboxServiceAuthenticator @Inject internal constructor(
    private val currentHttpCall: ActionScoped<HttpCall>,
    private val secretConfigVars: SecretConfigVars,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val httpCall = currentHttpCall.get()
        val secret = httpCall.requestHeaders[ExtraHttpHeaders.CRAFTING_SANDBOX_SECRET] ?: ""
        val sharedSecret = secretConfigVars
            .getSecret(CraftingSandboxSecretConfigKey.CRAFTING_SANDBOX_SHARED_SECRET)

        return if (secret.isNotBlank() && sharedSecret?.secureCompare(secret) == true) {
            MiskCaller(
                service = "crafting-sandbox",
                user = null,
                capabilities = setOf(),
            )
        } else {
            null
        }
    }
}
