package com.faire.direct

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.persistence.BrandDiscountQueries
import com.faire.layout.persistence.ElevateSignupDiscountQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Token-based, entity-free stand-in for the monolith `BrandDiscountsAggregator.getValidElevateDiscounts`
 * read that the product page's Faire Direct first-order incentive badge needs, served from Layout's own
 * `elevate_signup_discounts`, `retailers` and `brand_discounts` replicas.
 *
 * Returns null when the retailer is absent from the replica, mirroring the monolith caller's tolerance of
 * replica lag for a brand-new account. See [FaireDirectFirstOrderIncentiveResolver] for the parity
 * contract of the eligibility decision itself.
 */
@Singleton
internal class FaireDirectFirstOrderIncentiveService @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) {
    fun getFirstOrderIncentive(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): FaireDirectFirstOrderIncentive? {
        val now = clock.currentDateTime()

        return transactor.callReplicaReadOnly { session ->
            val retailerCurrency = RetailerQueries.findByTokenOrNull(session, retailerToken)?.currency
                ?: return@callReplicaReadOnly null
            val discount = ElevateSignupDiscountQueries.findByRetailerAndBrand(session, retailerToken, brandToken)
                ?: return@callReplicaReadOnly null

            FaireDirectFirstOrderIncentiveResolver.resolve(
                amountBps = discount.amountBps,
                maxAmountCents = discount.maxAmountCents,
                expiresAt = discount.expiresAt,
                claimedAt = discount.claimedAt,
                freeShippingUntil = discount.freeShippingUntil,
                retailerCurrency = retailerCurrency,
                now = now,
            ) {
                BrandDiscountQueries.hasUsedFaireDirectPercentageDiscount(
                    session = session,
                    retailerToken = retailerToken,
                    retailerCurrency = retailerCurrency,
                    brandToken = brandToken,
                )
            }
        }
    }
}
