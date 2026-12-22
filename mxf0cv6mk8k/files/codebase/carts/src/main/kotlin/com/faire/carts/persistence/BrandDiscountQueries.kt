package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder.State.CANCELED
import com.faire.proto.data.FaireMoney
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.joda.money.CurrencyUnit

internal object BrandDiscountQueries : EntityWithTokenQueries<DbBrandDiscount, BRAND_DISCOUNT>(DbBrandDiscount::class.java) {
    @YawnProjection
    data class BrandTokenAndRetailerTotal(
        val brandToken: Token<BRAND>,
        val retailerTotalMinor: Long,
    )

    @YawnProjection
    data class CreditTokenAndRetailerTotal(
        val creditToken: Token<BRAND_SPECIFIC_CREDIT>?,
        val retailerTotalMinor: Long,
    )

    fun hasUsedFaireDirectPercentageDiscount(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerCurrency: CurrencyUnit,
        brandToken: Token<BRAND>,
    ): Boolean {
        return session.createYawnCriteria(DbBrandDiscountTable) { discounts ->
            val brandOrders = join(discounts.brandOrder)
            addEq(discounts.type, BrandDiscount.Type.ELEVATE_SIGNUP)
            addEq(discounts.retailerToken, retailerToken)
            addEq(discounts.retailerCurrency, retailerCurrency)
            addEq(brandOrders.brandToken, brandToken)
            addNotEq(brandOrders.state, CANCELED)
            addOr(
                YawnRestrictions.gt(discounts.amountBps, 0L),
                // Percentage FD discounts that hit the maximum become fixed-amount BrandDiscounts.
                YawnRestrictions.gt(discounts.retailerAmountMinor, 0L),
            )
        }.exists()
    }

    /**
     * Returns the amount in retailer currency of [type] discount already used by the retailer per brand. The
     * returned map only contains entries for brands where some discount was already used.
     */
    fun getUsedDiscountRetailerAmount(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerCurrency: CurrencyUnit,
        brandTokens: Set<Token<BRAND>>,
        type: BrandDiscount.Type,
    ): Map<Token<BRAND>, FaireMoney> {
        return session.createYawnProjectedCriteria(DbBrandDiscountTable) { discounts ->
            val brandOrders = join(discounts.brandOrder)
            addEq(discounts.type, type)
            addEq(discounts.retailerToken, retailerToken)
            addEq(discounts.retailerCurrency, retailerCurrency)
            addIn(brandOrders.brandToken, brandTokens)
            addNotEq(brandOrders.state, CANCELED)
            project(
                BrandDiscountQueries_BrandTokenAndRetailerTotalProjection.create(
                    brandToken = YawnProjections.groupBy(brandOrders.brandToken),
                    retailerTotalMinor = YawnProjections.sum(discounts.retailerAmountMinor),
                ),
            )
        }
            .list()
            .associate { it.brandToken to moneyOf(it.retailerTotalMinor, retailerCurrency) }
    }

    /**
     * Returns the number of minor units already applied against each `BRAND_SPECIFIC_CREDIT` in [creditTokens]. The
     * returned map only contains entries for credits with some applied usage.
     *
     * KNOWN GAP vs. `orders.brand_orders.BrandDiscountQueries.getAppliedCredits`: the monolith method also counts
     * the amount rolled over into a child credit when the original was split (`brand_specific_credits` rows whose
     * `parent_credit_token` is one of [creditTokens]). Adding that here needs an index on
     * `brand_specific_credits.parent_credit_token`, which doesn't exist today — that's a separate single-table
     * migration, so it's left for a follow-up rather than bundled into this PR's `brand_discounts` migration.
     */
    fun getAppliedCredits(
        session: ReadSession,
        creditTokens: Set<Token<BRAND_SPECIFIC_CREDIT>>,
    ): Map<Token<BRAND_SPECIFIC_CREDIT>, Long> {
        return session.createYawnProjectedCriteria(DbBrandDiscountTable) { discounts ->
            addEq(discounts.type, BrandDiscount.Type.BRAND_SPECIFIC_CREDIT)
            addIn(discounts.appliedBrandSpecificCreditToken, creditTokens)
            project(
                BrandDiscountQueries_CreditTokenAndRetailerTotalProjection.create(
                    creditToken = YawnProjections.groupBy(discounts.appliedBrandSpecificCreditToken),
                    retailerTotalMinor = YawnProjections.sum(discounts.retailerAmountMinor),
                ),
            )
        }
            .list()
            .mapNotNull { row -> row.creditToken?.let { it to row.retailerTotalMinor } }
            .toMap()
    }

    /**
     * Returns the number of cents of [type] discount already used by the retailer per brand, in the retailer's
     * currency. The returned map only contains entries for brands where some discount was already used.
     */
    fun getUsedDiscountCentsInRetailerCurrency(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
        type: BrandDiscount.Type,
    ): Map<Token<BRAND>, Long> {
        return session.createYawnProjectedCriteria(DbBrandDiscountTable) { discounts ->
            val brandOrders = join(discounts.brandOrder)
            addEq(discounts.type, type)
            addEq(discounts.retailerToken, retailerToken)
            addIn(brandOrders.brandToken, brandTokens)
            addNotEq(brandOrders.state, CANCELED)
            project(
                BrandDiscountQueries_BrandTokenAndRetailerTotalProjection.create(
                    brandToken = YawnProjections.groupBy(brandOrders.brandToken),
                    retailerTotalMinor = YawnProjections.sum(discounts.retailerAmountMinor),
                ),
            )
        }
            .list()
            .associate { it.brandToken to it.retailerTotalMinor }
    }
}
