package com.faire.layout.brand_page.referral_tile

import com.faire.referrals.r2b.R2BOneClickReferralTileArm

data class ReferralTileDecisionEvent(
    val decision: ReferralTileDecision,
    val requestId: String?,
    val arm: R2BOneClickReferralTileArm?,
    val ineligibleReason: String? = null,
    val suppressedReason: String? = null,
    val row: ReferralTileRowContext? = null,
    val inputRequired: Boolean? = null,
    val viewWindow: ReferralTileViewWindow? = null,
) {
    fun missingField(): String? = when {
        decision != ReferralTileDecision.WITHHELD_INELIGIBLE && row == null -> "row"
        decision == ReferralTileDecision.WITHHELD_INELIGIBLE && ineligibleReason == null -> "ineligible_reason"
        decision == ReferralTileDecision.WITHHELD_SUPPRESSED && suppressedReason == null -> "suppressed_reason"
        else -> null
    }
}
