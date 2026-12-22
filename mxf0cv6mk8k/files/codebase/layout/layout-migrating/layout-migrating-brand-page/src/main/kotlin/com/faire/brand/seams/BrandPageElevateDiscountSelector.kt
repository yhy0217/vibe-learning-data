package com.faire.brand.seams

import org.joda.time.DateTime

/**
 * The one definition of which Elevate sign-up discount the brand page shows, shared by both
 * [BrandPageFaireFundedPromoDataLoader] loaders.
 *
 * Reproduces `ElevateSignupDiscountQueries.getUnclaimedElevateDiscountForRetailerAndBrand`.
 */
object BrandPageElevateDiscountSelector {
    /**
     * The unclaimed, unexpired candidate with the latest `expiresAt`, or null when there is none.
     *
     * - A candidate is unclaimed when `claimedAt` is null.
     * - A candidate is unexpired when `expiresAt > now` (strictly greater, so a discount expiring exactly at [now] is
     *   expired). A null `expiresAt` never matches, as with the SQL `>` comparison.
     * - Among the matches the latest `expiresAt` wins. Exact ties are not defined by that query
     *   (`ORDER BY expires_at DESC LIMIT 1`); here the first of the tied candidates is returned.
     */
    fun selectUnclaimedElevateDiscount(
        candidates: List<BrandPageElevateDiscountCandidate>,
        now: DateTime,
    ): BrandPageElevateDiscount? {
        return candidates
            .filter { it.claimedAt == null && it.expiresAt != null && it.expiresAt.isAfter(now) }
            .maxWithOrNull(compareBy { it.expiresAt })
            ?.let {
                BrandPageElevateDiscount(
                    amountBps = it.amountBps,
                    maxAmount = it.maxAmount,
                    bonusAmount = it.bonusAmount,
                    expiresAt = it.expiresAt,
                )
            }
    }
}
