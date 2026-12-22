package com.faire.pdp.producers

import com.faire.proto.badges.Badge

object ProductHeaderTagBadgeSections {
    // Priority order within this set is established by Badge.priority, set by BadgesService.
    // PRODUCT_SALES_INSIGHT carries "Top X% in [category]"; bestseller variants carry "Bestseller";
    // NEW_BADGE carries "New".
    val DEMAND_SIGNAL_BADGE_TYPES = setOf(
        Badge.BadgeType.PRODUCT_SALES_INSIGHT,
        Badge.BadgeType.FAIRE_BESTSELLER,
        Badge.BadgeType.BRAND_BESTSELLER,
        Badge.BadgeType.SHOPIFY_BESTSELLER,
        Badge.BadgeType.NEW_BADGE,
        Badge.BadgeType.TRENDING_V2,
    )
}
