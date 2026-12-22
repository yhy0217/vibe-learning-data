package com.faire.misk.portkey

import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.misk.inject.KAbstractModule
import com.faire.secret_config_vars.SecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import jakarta.inject.Singleton
import misk.ApplicationInterceptor
import misk.scope.ActionScopedProviderModule
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator
import misk.web.mdc.LogContextProvider
import java.util.Optional

/**
 * Authenticates requests that Portkey forwards on behalf of Faire users, resolves the verified caller's Okta
 * `App-FaireAdmin-*` groups via [com.faire.vendor.okta.OktaUserGroupsClient] against
 * [com.faire.capabilities.AdminTeamConfiguration] onto `MiskCaller.capabilities` and [PortkeyUser.capabilities],
 * enforces method-level [com.faire.capabilities.RequiredCapabilities] on [PortkeyUserAccess] actions, and populates
 * [EMAIL_SHA256_MDC_KEY] and [CAPABILITIES_COUNT_MDC_KEY] request log fields.
 *
 * A caller is only produced when [PORTKEY_SECRET_HEADER] matches [secretKey] (read on every request and compared in
 * constant time), the `email` claim of [USER_CLAIMS_HEADER] is a `@faire.com` or `@ext.faire.com` address, and Okta
 * confirms the user is active (with positive group lookups cached in Valkey). Inactive or missing users and transient
 * Okta lookup failures reject the request without being cached so subsequent requests retry immediately. Install
 * before [com.faire.misk.FaireMiskServiceModule] so this authenticator runs first, and bind
 * [com.faire.vendor.okta.OktaUserGroupsClient] (for example via [com.faire.vendor.okta.OktaUserGroupsModule]).
 */
class PortkeyUserAuthModule<KEY>(
    private val secretKey: KEY,
    private val teamEnvironmentName: String = Env.TOOLS2,
) : KAbstractModule() where KEY : Enum<*>, KEY : SecretConfigKey {
    override fun configure() {
        bind<PortkeyTeamEnvironment>().toInstance(PortkeyTeamEnvironment(RealEnv.create(teamEnvironmentName)))
        multibind<MiskCallerAuthenticator>().to<PortkeyUserAuthenticator>()
        multibind<ApplicationInterceptor.Factory>().to<PortkeyUserAuthorizationInterceptor.Factory>()
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<PortkeyUserAccess>(capabilities = listOf(CAPABILITY_PORTKEY_USER)),
        )
        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindProvider(
                    type = object : TypeLiteral<Optional<PortkeyUser>>() {},
                    providerType = ActionScopedOptionalPortkeyUserProvider::class,
                )
            }
        })
        val logContextBinder = newMapBinder<String, LogContextProvider>()
        logContextBinder.addBinding(EMAIL_SHA256_MDC_KEY).to(PortkeyUserEmailHashLogContextProvider::class.java)
        logContextBinder
            .addBinding(CAPABILITIES_COUNT_MDC_KEY)
            .to(PortkeyUserCapabilitiesCountLogContextProvider::class.java)
    }

    @Provides
    @Singleton
    internal fun providePortkeyUserSecret(secretConfigVars: SecretConfigVars): PortkeyUserSecret {
        return PortkeyUserSecret { secretConfigVars.getSecret(secretKey) }
    }

    companion object {
        const val PORTKEY_SECRET_HEADER = "x-portkey-secret"
        const val USER_CLAIMS_HEADER = "X-User-Claims"
        const val CAPABILITY_PORTKEY_USER = "portkey-user"
        const val EMAIL_SHA256_MDC_KEY = "calling_principal_email_sha256"
        const val CAPABILITIES_COUNT_MDC_KEY = "calling_principal_capabilities_count"
    }
}
