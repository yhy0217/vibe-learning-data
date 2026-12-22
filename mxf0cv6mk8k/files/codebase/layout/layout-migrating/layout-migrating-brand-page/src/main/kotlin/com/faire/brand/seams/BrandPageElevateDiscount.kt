package com.faire.brand.seams

import com.faire.proto.data.FaireMoney
import org.joda.time.DateTime

/**
 * An Elevate sign-up discount that a retailer has been granted for a brand and not yet claimed.
 * Mirrors the fields of `DbElevateSignupDiscount` that the brand page reads.
 */
data class BrandPageElevateDiscount(
    val amountBps: Long,
    val maxAmount: FaireMoney?,
    val bonusAmount: FaireMoney,
    val expiresAt: DateTime?,
)
