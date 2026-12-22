package com.faire.layout.brand_page.referral_tile

enum class ReferralTileDecision(val eventName: String) {
    SERVED("served"),
    WITHHELD_INELIGIBLE("withheld_ineligible"),
    WITHHELD_SUPPRESSED("withheld_suppressed"),
    WITHHELD_CONTROL("withheld_control"),
}
