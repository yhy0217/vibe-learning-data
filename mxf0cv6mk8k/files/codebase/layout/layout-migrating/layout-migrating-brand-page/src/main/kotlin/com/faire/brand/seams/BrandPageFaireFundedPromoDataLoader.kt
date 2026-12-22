package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import org.joda.time.DateTime

/**
 * The data reads behind the Faire-funded promos on the brand page.
 */
interface BrandPageFaireFundedPromoDataLoader {
    /**
     * Every read the Faire-funded promos make for a signed-in retailer, except the brand's first-year-value
     * classification, which only some new-arrivals promos need. Implementations run all of them in one read
     * transaction, in this order: the retailer, the brand, the Elevate sign-up discounts once per sign-up promo,
     * then the open cart offer.
     *
     * Semantics to reproduce:
     * - Elevate sign-up discounts: every discount the retailer holds for the brand, claimed or not, expired or not.
     *   Implementations only run the query. They must not filter on `claimedAt` or `expiresAt`, and must not pick
     *   between rows: [BrandPageElevateDiscountSelector.selectUnclaimedElevateDiscount] applies the shared selection.
     *   The query is keyed on the retailer and brand ids, and the brand's `active` flag is NOT checked.
     * - Open cart offer: the retailer's OPEN_CART_FOLLOWUP_INCENTIVE offer from the brand. Only an offer in state
     *   ELIGIBLE counts, and it is live when `expireAt` is null (never expires) or `expireAt > now`. The query is a
     *   unique result, so more than one match is an error, not "pick one".
     */
    fun loadFaireFundedPromoData(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        now: DateTime,
    ): BrandPageFaireFundedPromoData

    /**
     * The brand's first-year-value classification, or null when the brand has none. The new-arrivals free shipping
     * promo treats null as `BRAND_FIRST_YEAR_VALUE_CLASSIFICATION_UNKNOWN`.
     */
    fun getBrandFirstYearValueClassification(brandToken: Token<BRAND>): BrandFirstYearValueClassification?
}
