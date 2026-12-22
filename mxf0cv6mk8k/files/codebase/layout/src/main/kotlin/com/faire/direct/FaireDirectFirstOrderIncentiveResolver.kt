package com.faire.direct

import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

/**
 * The displayable Faire Direct sign-up (ELEVATE_SIGNUP) percentage incentive for one retailer/brand pair.
 *
 * [amountBps] is the percentage to display, and [maxPercentageDiscountAmount] the cap on that percentage
 * expressed in the retailer's *current* currency.
 */
internal data class FaireDirectFirstOrderIncentive(
    val amountBps: Long,
    val maxPercentageDiscountAmount: FaireMoney?,
)

/**
 * Layout-native re-implementation of the displayable slice of the monolith's
 * `BrandDiscountsAggregator.getValidElevateDiscounts` -> `FaireDirectBrandDiscountGenerator.generate` path,
 * for the single caller shape the product page uses: no brand order, no cart, no already-generating
 * discounts, no promo code.
 *
 * Parity contract with `FaireDirectBrandDiscountGenerator` under that caller shape:
 * - Only percentage discounts are displayable. The fixed-amount branch
 *   (`generateFixedAmountDiscount`) never populates `amountBps`/`originalAmountBps`, so the product page
 *   discards it; [amountBps] <= 0 therefore resolves to null instead of being ported.
 * - With `maxAvailableAmountToDiscount == null` and no generating discounts, the monolith's
 *   `getDiscountAmounts` leaves `BrandDiscount.amountBps` equal to the row's `amountBps` (or 0), and
 *   always sets `originalAmountBps` to the row's `amountBps`. The product page reads `amountBps`, falling
 *   back to `originalAmountBps`, so the displayed percentage is always the row's `amountBps`. The two
 *   fields are therefore collapsed into [amountBps] and only the null/non-null decision is reproduced.
 * - The monolith reads `maxAmountCents!!`, so a percentage row with no cap throws there. The writer
 *   (`DbElevateSignupDiscountFactory.createPercentageDiscount`) always sets a cap, so this is
 *   unreachable; [maxPercentageDiscountAmount] is nullable here so that the no-cap case degrades to the
 *   uncapped copy rather than failing the page.
 * - The cap is labelled with the retailer's current currency, not the discount row's `currency` column,
 *   matching the monolith's `moneyOf(maxAmountCents, dbRetailer.currency)`. No FX conversion happens in
 *   either implementation.
 */
internal object FaireDirectFirstOrderIncentiveResolver {
    fun resolve(
        amountBps: Long,
        maxAmountCents: Long?,
        expiresAt: DateTime?,
        claimedAt: DateTime?,
        freeShippingUntil: DateTime?,
        retailerCurrency: CurrencyUnit,
        now: DateTime,
        hasUsedPercentageDiscount: () -> Boolean,
    ): FaireDirectFirstOrderIncentive? {
        if (amountBps <= 0) return null

        val hasFreeShipping = freeShippingUntil?.isAfter(now) == true
        val isExpired = expiresAt != null && !expiresAt.isAfter(now)
        if (isExpired && claimedAt == null) return null
        if (!hasFreeShipping && (isExpired || hasUsedPercentageDiscount())) return null

        return FaireDirectFirstOrderIncentive(
            amountBps = amountBps,
            maxPercentageDiscountAmount = maxAmountCents?.let { moneyOf(it, retailerCurrency) },
        )
    }
}
