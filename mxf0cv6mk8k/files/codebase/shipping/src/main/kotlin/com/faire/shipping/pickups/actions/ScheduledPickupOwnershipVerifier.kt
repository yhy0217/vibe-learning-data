package com.faire.shipping.pickups.actions

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shipments.ScheduledPickupQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class ScheduledPickupOwnershipVerifier @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun verifyScheduledPickupOwnership(
        scheduledPickupToken: Token<TokenType.SCHEDULED_PICKUP>,
        brandToken: Token<TokenType.BRAND>,
    ) {
        val pickupBrandToken = transactor.callPrimaryReadOnly { session ->
            ScheduledPickupQueries.findByTokenOrNull(session, scheduledPickupToken)?.brandToken
        }
        if (pickupBrandToken != brandToken) {
            throw unauthorized()
        }
    }
}
