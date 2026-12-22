package com.faire.pdp.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.session.RetailerSessionData
import com.faire.pdp.PdpSetting.VERIFIED_PRICE_BADGE_XP_260601
import com.faire.pdp.ProductPageSetting.VERIFIED_PRICE_BADGE_REDESIGN_XP_261013
import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType.VERIFIED_PRICE
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType.VERIFIED_WSP_PRICE
import com.faire.settings.Settings

/**
 * Shared by the monolith's PDP producers and Layout's ports of them, so the two experiments' exposure and
 * visibility rules have exactly one definition. [settingNamesToAssign] takes the verifications map rather than
 * either module's `VerifiedExternalPricesByOptionToken` wrapper, because each declares its own private copy.
 */
object VerifiedPriceBadgeGate {
    data class BadgeVisibility(
        val legacyBadge: Boolean,
        val serverDrivenBadge: Boolean,
    ) {
        val showsNothing: Boolean = !legacyBadge && !serverDrivenBadge
    }

    fun visibilityFor(settings: Settings, retailerSessionData: RetailerSessionData): BadgeVisibility {
        return BadgeVisibility(
            legacyBadge = settings.get(retailerSessionData, VERIFIED_PRICE_BADGE_XP_260601),
            serverDrivenBadge = settings.get(retailerSessionData, VERIFIED_PRICE_BADGE_REDESIGN_XP_261013),
        )
    }

    fun settingNamesToAssign(
        verifiedExternalPrices: Map<Token<PRODUCT_OPTION>, List<VerifiedExternalPrice>>,
    ): Set<String> {
        val verifications = verifiedExternalPrices.values.flatten()
        if (verifications.isEmpty()) {
            return setOf()
        }

        val settingNames = mutableSetOf(VERIFIED_PRICE_BADGE_REDESIGN_XP_261013.name)
        if (verifications.any { affectsLegacyBadge(it.badgeType) }) {
            settingNames += VERIFIED_PRICE_BADGE_XP_260601.name
        }
        return settingNames
    }

    fun affectsLegacyBadge(badgeType: VerifiedExternalPriceBadgeType): Boolean {
        return when (badgeType) {
            VERIFIED_PRICE -> true
            VERIFIED_WSP_PRICE -> false
        }
    }
}
