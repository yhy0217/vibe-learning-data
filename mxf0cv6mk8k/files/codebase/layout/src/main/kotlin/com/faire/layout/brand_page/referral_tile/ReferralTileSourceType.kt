package com.faire.layout.brand_page.referral_tile

enum class ReferralTileSourceType {
    POS_TABLE,
    BRAND_LEAD_NO_ACCOUNT,
    SEARCHED_BRAND,
    OWN_STALLED_REFERRAL,
    UNKNOWN,
    ;

    companion object {
        fun fromWire(sourceType: String): ReferralTileSourceType = entries.firstOrNull { it.name == sourceType } ?: UNKNOWN
    }
}
