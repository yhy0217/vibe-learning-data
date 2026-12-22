package com.faire.misk.authentication

import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.webserver.ExtraHttpHeaders
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall

/**
 * A caller authenticator to authenticate the Jenkins service by comparing
 * the secret passed in the header under the key X-JENKINS-FAIRE-SECRET
 * with the config key at JENKINS_SHARED_SECRET
 */
@Singleton
class JenkinsServiceAuthenticator @Inject internal constructor(
    private val currentHttpCall: ActionScoped<HttpCall>,
    private val secretConfigVars: SecretConfigVars,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val httpCall = currentHttpCall.get()
        val secret = httpCall.requestHeaders[ExtraHttpHeaders.JENKINS_FAIRE_SECRET] ?: ""
        val jenkinsSecret = secretConfigVars.getSecretWithFallback(
            JenkinsServiceSecretConfigKey.JENKINS_SHARED_SECRET,
            JenkinsServiceConfigKey.JENKINS_SHARED_SECRET,
        )
        // TODO(Sean Benoit): need to set this up in TF
        val ciSecret = secretConfigVars.getSecretOrThrow(BackendSecretConfigKey.FAIRE_CI_SECRET)
        // Supporting both JENKINS_SHARED_SECRET and FAIRE_CI_SECRET while we migrate off of the Jenkins one
        return if (secret.isNotBlank() && (jenkinsSecret.secureCompare(secret) || ciSecret.secureCompare(secret))) {
            MiskCaller(
                service = "jenkins",
                user = null,
                capabilities = setOf(),
            )
        } else {
            null
        }
    }
}
