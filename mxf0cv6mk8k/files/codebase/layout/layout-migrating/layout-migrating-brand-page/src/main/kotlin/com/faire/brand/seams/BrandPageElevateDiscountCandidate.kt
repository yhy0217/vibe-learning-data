package com.faire.brand.seams

import com.faire.proto.data.FaireMoney
import org.joda.time.DateTime

/**
 * One Elevate sign-up discount row a retailer holds for a brand, as read before any claimed or expiry filtering.
 * Mirrors the fields of `DbElevateSignupDiscount` that the brand page reads.
 */
data class BrandPageElevateDiscountCandidate(
    val claimedAt: DateTime?,
    val expiresAt: DateTime?,
    val amountBps: Long,
    val maxAmount: FaireMoney?,
    val bonusAmount: FaireMoney,
)
