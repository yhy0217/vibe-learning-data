package com.faire.layout.brand_page.referral_tile

sealed interface ReferralTileServingDecision {
    val eligibleForAssignment: Boolean

    data class Served(
        val candidate: ReferralTileCandidate,
        val viewWindow: ReferralTileViewWindow,
    ) : ReferralTileServingDecision {
        override val eligibleForAssignment: Boolean = true
    }

    data class Withheld(
        val reason: String,
        val suppressedReason: String?,
        val topRow: ReferralTileRowContext?,
        val viewWindow: ReferralTileViewWindow?,
        override val eligibleForAssignment: Boolean,
    ) : ReferralTileServingDecision
}
