package com.faire.misk.portkey

import com.faire.common.RedactedString
import com.faire.common.isNullOrBlank
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.AUTH))

internal fun interface PortkeyUserSecret {
    fun get(): RedactedString?
}

internal data class PortkeyTeamEnvironment(
    val env: Env,
)

@Singleton
internal class PortkeyUserAuthenticator @Inject constructor(
    private val currentHttpCall: ActionScoped<HttpCall>,
    private val secret: PortkeyUserSecret,
    private val claimsParser: PortkeyUserClaimsParser,
    private val userGroupsResolver: PortkeyUserGroupsResolver,
    private val teamEnvironment: PortkeyTeamEnvironment,
    private val adminTeamResolver: AdminTeamResolver,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val requestHeaders = currentHttpCall.get().requestHeaders
        val presentedSecret = requestHeaders[PortkeyUserAuthModule.PORTKEY_SECRET_HEADER] ?: return null
        val expectedSecret = secret.get()
        if (expectedSecret.isNullOrBlank()) {
            slowLogger.warn("portkey-secret-unset") {
                "Rejecting Portkey request: the configured Portkey secret is unset or blank"
            }
            return null
        }
        if (!expectedSecret.secureCompare(presentedSecret)) {
            slowLogger.warn("portkey-secret-mismatch") {
                "Rejecting Portkey request: ${PortkeyUserAuthModule.PORTKEY_SECRET_HEADER} does not match"
            }
            return null
        }
        val rawClaims = requestHeaders[PortkeyUserAuthModule.USER_CLAIMS_HEADER]
        if (rawClaims == null) {
            slowLogger.warn("portkey-claims-missing") {
                "Rejecting Portkey request: ${PortkeyUserAuthModule.USER_CLAIMS_HEADER} header is missing"
            }
            return null
        }
        val claims = claimsParser.parseClaims(rawClaims)
        if (claims == null) {
            slowLogger.warn("portkey-claims-invalid") {
                "Rejecting Portkey request: ${PortkeyUserAuthModule.USER_CLAIMS_HEADER} is malformed or has no valid Faire employee email"
            }
            return null
        }
        val adminGroupNames = when (val resolvedGroups = userGroupsResolver.resolve(claims.email)) {
            is PortkeyResolvedUserGroups.Active -> resolvedGroups.adminGroupNames
            PortkeyResolvedUserGroups.InactiveOrNotFound -> {
                slowLogger.warn("portkey-okta-user-inactive") {
                    "Rejecting Portkey request: Okta reported caller inactive or not found"
                }
                return null
            }
            PortkeyResolvedUserGroups.LookupFailed -> return null
        }
        val resolvedCapabilities = adminTeamResolver.resolveCapabilities(teamEnvironment.env, adminGroupNames)
        val capabilities = setOf(PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER) + resolvedCapabilities.map { it.name }
        return MiskCaller(user = claims.email.emailAddress, capabilities = capabilities)
    }
}
