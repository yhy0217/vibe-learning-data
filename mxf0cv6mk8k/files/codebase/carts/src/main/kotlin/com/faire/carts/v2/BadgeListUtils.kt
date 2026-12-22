package com.faire.carts.v2

import com.faire.proto.badges.Badge.BadgeType.BRAND_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.proto.badges.Badge.BadgeType.SHOPIFY_BESTSELLER
import com.faire.proto.badges.BadgeList
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val BADGE_TYPES_TO_SHOW = setOf(
    FAIRE_BESTSELLER,
    BRAND_BESTSELLER,
    NEW_BADGE,
    SHOPIFY_BESTSELLER,
)

@Singleton
internal class CartBadgeListProcessor @Inject constructor() {
    fun getBadgeListForCartItem(
        badgeList: BadgeList,
    ): BadgeList {
        val processedBadges = badgeList.badges.filter { it.type in BADGE_TYPES_TO_SHOW }
        val xpSettingNames = mutableSetOf<String>()
        for (badge in processedBadges) {
            xpSettingNames.addAll(badge.xpSettings)
            if (badge.displayToUser == true) break
        }

        return BadgeList(badges = processedBadges.toList(), badgeXpSettings = xpSettingNames.toList())
    }
}
