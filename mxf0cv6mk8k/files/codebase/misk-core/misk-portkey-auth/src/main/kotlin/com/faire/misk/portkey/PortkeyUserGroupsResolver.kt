package com.faire.misk.portkey

import com.faire.common.filterToSet
import com.faire.core.email.EmailAddress
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.portkey.metrics.PortkeyUserGroupsLookupMetric
import com.faire.misk.portkey.metrics.PortkeyUserGroupsLookupMetric.Outcome
import com.faire.vendor.okta.OktaUserGroupsClient
import com.faire.vendor.okta.OktaUserGroupsException
import com.faire.vendor.okta.OktaUserGroupsResult
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.eclipse.jetty.http.HttpStatus

private const val ADMIN_GROUP_PREFIX = "App-FaireAdmin-"
private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.AUTH))

internal sealed interface PortkeyResolvedUserGroups {
    data class Active(
        val adminGroupNames: Set<String>,
    ) : PortkeyResolvedUserGroups

    data object InactiveOrNotFound : PortkeyResolvedUserGroups

    data object LookupFailed : PortkeyResolvedUserGroups
}

/**
 * Resolves a verified Portkey user's `App-FaireAdmin-*` Okta group names via [OktaUserGroupsClient].
 *
 * Inactive or missing Okta users return [PortkeyResolvedUserGroups.InactiveOrNotFound], and transient
 * [OktaUserGroupsException] (including HTTP 429 rate limits) or runtime failures return
 * [PortkeyResolvedUserGroups.LookupFailed] so authentication fails closed.
 */
@Singleton
internal class PortkeyUserGroupsResolver @Inject constructor(
    private val oktaUserGroupsClient: OktaUserGroupsClient,
) {
    fun resolve(email: EmailAddress): PortkeyResolvedUserGroups {
        val result = try {
            oktaUserGroupsClient.lookupAdminGroups(email)
        } catch (e: RuntimeException) {
            return handleOktaFailure(e)
        }
        return when (result) {
            is OktaUserGroupsResult.Active -> {
                recordOutcome(Outcome.ACTIVE)
                PortkeyResolvedUserGroups.Active(
                    adminGroupNames = result.groupNames.filterToSet { it.startsWith(ADMIN_GROUP_PREFIX) },
                )
            }
            OktaUserGroupsResult.InactiveOrNotFound -> {
                recordOutcome(Outcome.INACTIVE)
                PortkeyResolvedUserGroups.InactiveOrNotFound
            }
        }
    }

    private fun handleOktaFailure(cause: RuntimeException): PortkeyResolvedUserGroups.LookupFailed {
        val statusCode = (cause as? OktaUserGroupsException)?.statusCode
        if (statusCode == HttpStatus.TOO_MANY_REQUESTS_429) {
            recordOutcome(Outcome.RATE_LIMITED)
            slowLogger.warn(
                "portkey-okta-groups-rate-limited",
                cause,
                { "Okta rate limited Portkey group lookup; rejecting request without caching" },
            ) {
                CustomLogDetails.metadata("statusCode" to HttpStatus.TOO_MANY_REQUESTS_429)
            }
        } else {
            recordOutcome(Outcome.ERROR)
            slowLogger.warn(
                "portkey-okta-groups-lookup-failed",
                cause,
                { "Okta lookup failed for Portkey caller; rejecting request" },
            ) {
                CustomLogDetails.metadata("statusCode" to (statusCode ?: -1))
            }
        }
        return PortkeyResolvedUserGroups.LookupFailed
    }

    private fun recordOutcome(outcome: Outcome) {
        PortkeyUserGroupsLookupMetric.increment(
            PortkeyUserGroupsLookupMetric.Labels.OUTCOME withValue outcome,
        )
    }
}
