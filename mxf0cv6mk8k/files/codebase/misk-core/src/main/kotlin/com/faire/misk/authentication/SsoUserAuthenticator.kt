package com.faire.misk.authentication

import com.faire.core.http.InternalServicesUtils
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.AuthenticatorSettings.SSO_IDENTITY_FROM_OKTA_TOKEN
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.IdentitySource
import com.faire.settings.Settings
import com.google.common.net.HttpHeaders
import jakarta.inject.Inject
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall
import java.util.Optional

private const val TOKEN_IDENTITY_SETTING_FAILURE_LOG_KEY = "sso-token-identity-setting-failure"
private const val HEADER_FALLBACK_LOG_KEY = "sso-identity-header-fallback"
private const val HEADER_FALLBACK_LOG_MESSAGE = "SSO identity resolved from forwarded identity headers"
private const val NO_CALLING_SERVICE = "none"
private const val HOST_METADATA = "host"
private const val HTTP_METHOD_METADATA = "httpMethod"
private const val PATH_METADATA = "path"
private const val USER_AGENT_METADATA = "userAgent"
private const val CALLING_SERVICE_METADATA = "callingService"
private const val AUTHORIZATION_SCHEME_METADATA = "authorizationScheme"

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.AUTH))

class SsoUserAuthenticator @Inject internal constructor(
    private val currentHttpCall: ActionScoped<HttpCall>,
    private val ssoOktaCredentialObserver: SsoOktaCredentialObserver,
    private val settings: Optional<Settings>,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val httpCall = currentHttpCall.get()
        val requestHeaders = httpCall.requestHeaders
        val tokenObservation = ssoOktaCredentialObserver.observe(requestHeaders)
        val identity = SsoUserIdentityResolver.resolve(
            requestHeaders = requestHeaders,
            trustedTokenUser = tokenObservation.trustedTokenUser,
            tokenIdentityEnabled = isTokenIdentityEnabled(),
        )
        SsoOktaIdentityMetric.increment(
            SsoOktaIdentityMetric.Labels.AUDIENCE_ACCEPTED withValue tokenObservation.audienceAccepted,
            SsoOktaIdentityMetric.Labels.EMAIL_MATCHES_HEADER withValue tokenObservation.emailMatchesHeader,
            SsoOktaIdentityMetric.Labels.IDENTITY_SOURCE withValue identity.source,
        )
        if (identity.source == IdentitySource.HEADER_FALLBACK) {
            logHeaderFallback(httpCall)
        }
        val user = identity.user ?: return null

        return MiskCaller(
            service = null,
            user = user,
            capabilities = setOf(CAPABILITY_VERIFIED_INTERNAL_USER, CAPABILITY_USER),
        )
    }

    private fun isTokenIdentityEnabled(): Boolean {
        val defaultValue = SSO_IDENTITY_FROM_OKTA_TOKEN.metadata.defaultValue
        return try {
            settings.map { it.get(SSO_IDENTITY_FROM_OKTA_TOKEN) }.orElse(defaultValue)
        } catch (exception: Exception) {
            slowLogger.warn(TOKEN_IDENTITY_SETTING_FAILURE_LOG_KEY, exception) {
                "Failed to read SSO_IDENTITY_FROM_OKTA_TOKEN in SSO authenticator, using its default value"
            }
            defaultValue
        }
    }

    private fun logHeaderFallback(httpCall: HttpCall) {
        val requestHeaders = httpCall.requestHeaders
        val host = httpCall.url.host
        val callingService = InternalServicesUtils.getCallingServiceName(requestHeaders)
        slowLogger.info(
            key = "$HEADER_FALLBACK_LOG_KEY:$host:${callingService ?: NO_CALLING_SERVICE}",
            messageSupplier = { HEADER_FALLBACK_LOG_MESSAGE },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    buildMap {
                        put(HOST_METADATA, host)
                        put(HTTP_METHOD_METADATA, httpCall.dispatchMechanism.method)
                        put(PATH_METADATA, httpCall.url.encodedPath)
                        requestHeaders[HttpHeaders.USER_AGENT]?.let { put(USER_AGENT_METADATA, it) }
                        callingService?.let { put(CALLING_SERVICE_METADATA, it) }
                        put(
                            AUTHORIZATION_SCHEME_METADATA,
                            SsoOktaAuthorizationScheme.fromAuthorizationHeader(
                                requestHeaders[HttpHeaders.AUTHORIZATION],
                            ).name.lowercase(),
                        )
                    },
                )
            },
        )
    }

    companion object {
        // This is set by SSO: https://github.com/buzzfeed/sso/blob/main/docs/sso_config.md#headers
        const val USER_HEADER = "X-Forwarded-User"
        const val EMAIL_HEADER = "X-Forwarded-Email"

        internal const val CAPABILITY_VERIFIED_INTERNAL_USER = "sso-verified-user"

        // This is only used by backfila.
        private const val CAPABILITY_USER = "users"
    }
}
