package com.faire.misk.authentication

import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.USER
import com.faire.core.session.SessionDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * In-process [CapabilitiesClient] that resolves capabilities from Okta group memberships using
 * [SsoTeamsConfiguration] mappings. No RPC overhead — everything is resolved from the current
 * request's [SsoSessionData].
 */
@Singleton
internal class SsoCapabilitiesClient @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val configurations: Set<@JvmSuppressWildcards SsoTeamsConfiguration>,
) : CapabilitiesClient() {

    override fun hasCapabilities(
        userToken: Token<USER>,
        accountUserToken: Token<ACCOUNT_USER>?,
        capabilitiesRequired: Set<CapabilityEnum>,
        overrideCapabilitiesAdminTesting: Boolean,
        authenticationToken: String?,
        quiet: Boolean,
    ): CapabilityResponse {
        val sessionData = sessionDataProvider.get() as? SsoSessionData
            ?: return CapabilityResponse(
                capabilityResult = CapabilityResult.NO_ACCESS_TO_CAPABILITIES,
                missingCapabilities = listOf(),
                wouldDenyCapabilities = null,
            )

        val resolvedCapabilities = configurations
            .flatMap { it.groupMappings }
            .filter { it.oktaGroupName in sessionData.groups }
            .flatMapTo(mutableSetOf()) { it.capabilities }

        val missing = capabilitiesRequired - resolvedCapabilities
        return if (missing.isEmpty()) {
            CapabilityResponse(
                capabilityResult = CapabilityResult.HAS_CAPABILITIES,
                missingCapabilities = listOf(),
                wouldDenyCapabilities = false,
            )
        } else {
            CapabilityResponse(
                capabilityResult = CapabilityResult.DENIED_CAPABILITIES,
                missingCapabilities = missing.map { it.name },
                wouldDenyCapabilities = true,
            )
        }
    }
}
