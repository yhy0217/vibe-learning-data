package com.faire.misk.sessions

import com.faire.capabilities.LocalCapabilitiesClientModule
import com.faire.capabilities.RpcCapabilitiesClientModule
import com.faire.core.session.AuthenticationTokenProvider
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.WriteModeAdjudicatorModule
import com.faire.core.session.jwt.SessionsJwtModule
import com.faire.misk.authentication.SsoCapabilitiesClientModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_ONLY_VIA_JWT
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_ONLY_VIA_SESSIONS
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_MINIMAL
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_VIA_JWT
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_VIA_SESSIONS
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.SSO_VIA_OIDC_PROXY
import com.google.inject.TypeLiteral
import misk.scope.ActionScopedProviderModule
import java.util.Optional

class MiskSessionsModule(
    private val sessionsMode: SessionsMode,
) : ActionScopedProviderModule() {
    enum class SessionsMode {
        // RPC lookup of auth tokens back to sessions service
        @Deprecated(
            message = "Guarantees a query to sessions service on every request, even when not required.",
            replaceWith = ReplaceWith("READ_ONLY_VIA_JWT"),
        )
        READ_ONLY_VIA_SESSIONS,

        @Deprecated(
            message = "Guarantees a query to sessions service on every request, even when not required.",
            replaceWith = ReplaceWith("READ_WRITE_VIA_JWT"),
        )
        READ_WRITE_VIA_SESSIONS,

        // JWT parsing of auth tokens with occasional callbacks to sessions service
        READ_ONLY_VIA_JWT,
        READ_WRITE_VIA_JWT,

        /*
        * Minimal install used for testing purposes or for the sessions service itself.
        * Does not install some modules so alternate implementations can be used.
        */
        READ_WRITE_MINIMAL,

        // For usage with ingress_sso (oauth2 proxy)
        SSO_VIA_OIDC_PROXY,
    }

    override fun configureProviders() {
        when (sessionsMode) {
            READ_ONLY_VIA_SESSIONS -> {
                bindProvider(
                    type = nullableSessionDataAndAuthTokenType,
                    providerType = ReadOnlyActionScopedSessionDataAndAuthenticationTokenProvider::class,
                )
                bind<SessionDataLookupService>().to<SessionDataLookupViaSessionsService>()
                install(RpcCapabilitiesClientModule)
            }
            READ_WRITE_VIA_SESSIONS -> {
                bindProvider(
                    type = nullableSessionDataAndAuthTokenType,
                    providerType = WritableActionScopedSessionDataAndAuthenticationTokenProvider::class,
                )
                bind<SessionDataLookupService>().to<SessionDataLookupViaSessionsService>()
                install(RpcCapabilitiesClientModule)
            }
            READ_ONLY_VIA_JWT -> {
                bindProvider(
                    type = nullableSessionDataAndAuthTokenType,
                    providerType = ReadOnlyActionScopedSessionDataAndAuthenticationTokenProvider::class,
                )
                bind<SessionDataLookupService>().to<SessionDataLookupViaJwtService>()
                install(LocalCapabilitiesClientModule)
                install(SessionsJwtModule)
            }
            READ_WRITE_VIA_JWT -> {
                bindProvider(
                    type = nullableSessionDataAndAuthTokenType,
                    providerType = WritableActionScopedSessionDataAndAuthenticationTokenProvider::class,
                )
                bind<SessionDataLookupService>().to<SessionDataLookupViaJwtService>()
                install(LocalCapabilitiesClientModule)
                install(SessionsJwtModule)
            }
            READ_WRITE_MINIMAL -> {
                bindProvider(
                    type = nullableSessionDataAndAuthTokenType,
                    providerType = WritableActionScopedSessionDataAndAuthenticationTokenProvider::class,
                )
                bind<SessionDataLookupService>().to<SessionDataLookupViaJwtService>()
            }
            SSO_VIA_OIDC_PROXY -> {
                bindProvider(
                    type = nullableSessionDataAndAuthTokenType,
                    providerType = SsoActionScopedSessionDataProvider::class,
                )
                bind<SessionDataLookupService>().to<SsoSessionDataLookupService>()
                install(SsoCapabilitiesClientModule)
            }
        }
        bindProvider(
            type = nullableSessionDataType,
            providerType = MiskOptionalSessionDataProvider::class,
        )
        bind<SessionDataProvider>().to<MiskSessionDataProvider>()
        install(WriteModeAdjudicatorModule)
        bind<AuthenticationTokenProvider>().to<MiskAuthenticationTokenProvider>()
        install(RealSessionsApiModule())
    }
}

private val nullableSessionDataType = object : TypeLiteral<Optional<SessionData>>() {}
private val nullableSessionDataAndAuthTokenType = object :
    TypeLiteral<Optional<SessionDataAndAuthenticationToken>>() {}
