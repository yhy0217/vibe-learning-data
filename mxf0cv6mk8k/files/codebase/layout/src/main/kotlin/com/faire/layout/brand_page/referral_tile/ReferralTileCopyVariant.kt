package com.faire.layout.brand_page.referral_tile

enum class ReferralTileCopyVariant {
    POS,
    SEARCH,
    PRIOR_REFERRAL,
    FALLBACK,
    ;

    companion object {
        fun of(sourceType: ReferralTileSourceType, hasPriorReferralSentAt: Boolean): ReferralTileCopyVariant =
            when (sourceType) {
                ReferralTileSourceType.POS_TABLE, ReferralTileSourceType.BRAND_LEAD_NO_ACCOUNT -> POS
                ReferralTileSourceType.SEARCHED_BRAND -> SEARCH
                ReferralTileSourceType.OWN_STALLED_REFERRAL -> if (hasPriorReferralSentAt) PRIOR_REFERRAL else FALLBACK
                ReferralTileSourceType.UNKNOWN -> FALLBACK
            }
    }
}
