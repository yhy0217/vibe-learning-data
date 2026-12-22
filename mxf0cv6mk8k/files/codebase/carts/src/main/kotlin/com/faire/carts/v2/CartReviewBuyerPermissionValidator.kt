package com.faire.carts.v2

import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.INVALID_REVIEWER_PERMISSIONS
import com.faire.core.http.safeExecute
import com.faire.persistence.Transactor
import com.faire.session.FilterUsersByCapabilitiesRequest
import com.faire.session.SessionsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartReviewBuyerPermissionValidator @Inject constructor(
    private val transactor: Transactor,
    private val sessionsClient: SessionsClient,
) {
    fun checkReviewersHaveBuyerPermissions(reviewerAccountUserTokens: Collection<String>) {
        if (reviewerAccountUserTokens.isEmpty()) {
            return
        }

        val accountUsersWithBuyerPermissions = getAccountUsersWithBuyerPermissions(
            reviewerAccountUserTokens.toList(),
        )
        if (accountUsersWithBuyerPermissions.size != reviewerAccountUserTokens.size) {
            throw BrandCartReviewRequestValidationException(INVALID_REVIEWER_PERMISSIONS)
        }
    }

    fun getAccountUsersWithBuyerPermissions(accountUserTokens: List<String>): List<String> {
        check(!transactor.inTransaction())

        return sessionsClient.FilterUsersByCapabilities().safeExecute(
            FilterUsersByCapabilitiesRequest(
                accountUserTokens = accountUserTokens,
                capabilityKeys = RetailerTeamConfiguration.RETAILER_BUYER.capabilities.map { it.name },
            ),
        ) { _, e -> throw e }.accountUsersWithCapabilities
    }
}
