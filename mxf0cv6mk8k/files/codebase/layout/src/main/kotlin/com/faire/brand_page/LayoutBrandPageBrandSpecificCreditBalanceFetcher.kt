package com.faire.brand_page

import com.faire.brand.seams.BrandPageBrandSpecificCreditBalanceFetcher
import com.faire.brand.seams.BrandPageRemainingCreditBalance
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.persistence.BrandSpecificCreditQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandSpecificCredit
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The retailer's non-expired credit balances with the brand, read from the replicated `brand_specific_credits` and
 * `brand_discounts` tables:
 * - credits are those of the retailer and brand, of [type] when given, with `expiresAt` strictly after now (a credit
 *   expiring exactly now is excluded);
 * - the balance is `amountMinor` minus the credit's applied brand discounts plus its child credits; child credits of a
 *   credit with no applied discounts are not counted (`BrandSpecificCreditQueries.getUnusedAmounts`);
 * - the currency is the first credit's;
 * - entries are sorted by `expiresAt`, and fully redeemed or over-redeemed credits are kept with a zero or negative
 *   balance.
 *
 * [getRemainingVolumePricingCredit] is the first volume-pricing entry, read from the replica like the others, so a
 * redemption that has not replicated yet still counts as unused.
 */
@Singleton
internal class LayoutBrandPageBrandSpecificCreditBalanceFetcher @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : BrandPageBrandSpecificCreditBalanceFetcher {
    override fun getNonExpiredCreditBalances(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        type: BrandSpecificCredit.BrandSpecificCreditType?,
    ): List<BrandPageRemainingCreditBalance> {
        return transactor.callReplicaReadOnly { session ->
            val credits = BrandSpecificCreditQueries.findNonExpiredByRetailerAndBrand(
                session = session,
                retailerToken = retailerToken,
                brandToken = brandToken,
                type = type,
                now = clock.currentDateTime(),
            )
            if (credits.isEmpty()) return@callReplicaReadOnly listOf()

            val retailerCurrency = credits.first().retailerCurrency
            val unusedAmounts = BrandSpecificCreditQueries.getUnusedAmounts(session = session, credits = credits)

            credits.sortedBy { it.expiresAt }.map { credit ->
                BrandPageRemainingCreditBalance(
                    creditToken = credit.token.id,
                    remainingCreditBalance = moneyOf(unusedAmounts.getValue(credit.token), retailerCurrency),
                    remainingCreditExpirationDate = credit.expiresAt.millis,
                    creditType = credit.type,
                )
            }
        }
    }

    override fun getRemainingVolumePricingCredit(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): BrandPageRemainingCreditBalance? {
        return getNonExpiredCreditBalances(
            retailerToken = retailerToken,
            brandToken = brandToken,
            type = BrandSpecificCredit.BrandSpecificCreditType.VOLUME_PRICING,
        ).firstOrNull()
    }
}
