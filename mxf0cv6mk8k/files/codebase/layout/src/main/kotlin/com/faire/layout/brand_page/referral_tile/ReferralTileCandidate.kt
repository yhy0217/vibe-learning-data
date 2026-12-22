package com.faire.layout.brand_page.referral_tile

import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import org.joda.time.DateTime

data class ReferralTileCandidate(
    val displayName: String,
    val inputRequired: Boolean,
    val heroImage: Image,
    val avatarImage: Image?,
    val maxReward: FaireMoney,
    val priorReferralSentAt: DateTime?,
    val row: ReferralTileRowContext,
)
