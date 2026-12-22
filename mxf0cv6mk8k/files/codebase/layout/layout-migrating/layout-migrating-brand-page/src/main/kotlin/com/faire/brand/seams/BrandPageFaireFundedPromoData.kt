package com.faire.brand.seams

import org.joda.time.DateTimeZone

/**
 * What [BrandPageFaireFundedPromoDataLoader.loadFaireFundedPromoData] reads for one retailer and brand.
 *
 * [retailerBestTimeZone] is the retailer's own best-guess time zone, or null when it has none; callers choose their
 * own fallback. [elevateSignupDiscountCandidates] serves both FAIRE_DIRECT_SIGN_UP_INCENTIVE and
 * FAIRE_DIRECT_SIGN_UP_INCENTIVE_WITH_FOI, since at most one of the two applies to a request.
 */
data class BrandPageFaireFundedPromoData(
    val retailerBestTimeZone: DateTimeZone?,
    val newArrivalsFreeShippingBrandData: BrandPageNewArrivalsFreeShippingBrandData,
    val elevateSignupDiscountCandidates: List<BrandPageElevateDiscountCandidate>,
    val openCartFollowupOffer: BrandPageOffer?,
)
