package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.AccountUserQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Utility class to determine if the team education banner should be shown to the user.
 */
@Singleton
internal class MultiUserTeamUtils @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun shouldShowTeamInformation(retailerToken: Token<RETAILER>): Boolean {
        return retailerHasActiveSubUsers(retailerToken)
    }

    private fun retailerHasActiveSubUsers(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            AccountUserQueries.retailerHasActiveSubUsers(session, retailerToken)
        }
    }
}
