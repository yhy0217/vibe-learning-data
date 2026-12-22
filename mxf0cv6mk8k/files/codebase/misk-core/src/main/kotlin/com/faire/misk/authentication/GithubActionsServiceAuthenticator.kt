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
 * A caller authenticator to authenticate the requests sent by GitHub Actions by
 * comparing the secret passed in the header under the key
 * X-GITHUB-ACTION-SHARED-SECRET with the config key at GITHUB_ACTIONS_SHARED_SECRET
 */
@Singleton
class GithubActionsServiceAuthenticator @Inject internal constructor(
    private val currentHttpCall: ActionScoped<HttpCall>,
    private val secretConfigVars: SecretConfigVars,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val httpCall = currentHttpCall.get()
        val secret = httpCall.requestHeaders[ExtraHttpHeaders.GITHUB_ACTION_SHARED_SECRET] ?: ""
        val sharedSecret = secretConfigVars
            .getSecret(GithubActionsSecretConfigKey.GITHUB_ACTIONS_SHARED_SECRET)

        return if (secret.isNotBlank() && sharedSecret?.secureCompare(secret) == true) {
            MiskCaller(
                service = "github-actions",
                user = null,
                capabilities = setOf(),
            )
        } else {
            null
        }
    }
}
