package com.faire.brand_page

import com.faire.brand.seams.BrandPageNextOrderReturnEligibilityChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.NextOrderReturnEligibilityQueries
import com.faire.orders.events.NextOrderReturnEligibility
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Whether the retailer's next order with the brand is return eligible: true only when the retailer and brand have
 * a `next_order_return_eligibilities` record in the ACTIVE state. A missing record, including one that has not been
 * replicated yet, answers false.
 */
@Singleton
internal class LayoutBrandPageNextOrderReturnEligibilityChecker @Inject constructor(
    private val transactor: Transactor,
) : BrandPageNextOrderReturnEligibilityChecker {
    override fun hasNextOrderEligibility(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            NextOrderReturnEligibilityQueries.singleOrNullByRetailerAndBrand(session, retailerToken, brandToken)
                ?.state == NextOrderReturnEligibility.State.ACTIVE
        }
    }
}
