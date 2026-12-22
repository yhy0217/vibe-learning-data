package com.faire.layout.brand_page.referral_tile

import com.faire.proto.data.ReferralCandidate
import org.joda.time.DateTime

data class ReferralTileRowContext(
    val entityType: ReferralCandidate.EntityType,
    val entityToken: String,
    val etlRunAt: DateTime?,
    val sourceType: ReferralTileSourceType,
    val heroImageType: ReferralCandidate.HeroImageType,
    val serverRankIndex: Int?,
)
