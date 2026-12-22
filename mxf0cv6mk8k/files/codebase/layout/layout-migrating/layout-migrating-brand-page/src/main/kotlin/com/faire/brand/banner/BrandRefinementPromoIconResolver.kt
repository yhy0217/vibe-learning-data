package com.faire.brand.banner

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSetting.BRAND_REFINEMENT_PROMO_BANNERS_XP_261215
import com.faire.proto.data.ColorTokenKey.CORE_BACKGROUND_PRIMARY_MARKET
import com.faire.proto.data.ColorTokenKey.CORE_ICON_PRIMARY
import com.faire.proto.data.ColorTokenKey.PROGRAM_SURFACE_PROMOTION_SECONDARY
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.BOOKMARK_TAG
import com.faire.proto.data.PromoDisplayText
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Recolours every promo display text icon to [CORE_ICON_PRIMARY] for viewers in the
 * [BRAND_REFINEMENT_PROMO_BANNERS_XP_261215] treatment, keeping each icon's glyph and background. Every icon that is
 * the discount tag ([BOOKMARK_TAG]) also moves its background to [PROGRAM_SURFACE_PROMOTION_SECONDARY], the discount
 * banner fill, whatever its promo type. Icons on the dark [CORE_BACKGROUND_PRIMARY_MARKET] fill keep their colour,
 * because a black glyph is not legible on it.
 *
 * Apply it only to promo card lists: banner offer cards reuse the same icons and keep their colours. Mobile app
 * requests stay in control through the setting's mobile apps segment.
 */
@Singleton
@TagProductArea(ProductArea.INSIDER)
class BrandRefinementPromoIconResolver @Inject internal constructor(
    private val settings: Settings,
) {
    fun resolve(promoDisplayTexts: List<PromoDisplayText>, sessionData: SessionData?): List<PromoDisplayText> {
        if (promoDisplayTexts.none { it.icon != null } || !isTreatment(sessionData)) return promoDisplayTexts
        return promoDisplayTexts.map { promo -> promo.copy(icon = promo.icon?.toTreatmentIcon()) }
    }

    private fun FaireIcon.toTreatmentIcon(): FaireIcon {
        if (backgroundColorToken == CORE_BACKGROUND_PRIMARY_MARKET) return this
        val blackIcon = copy(color = null, colorToken = CORE_ICON_PRIMARY)
        if (type != BOOKMARK_TAG) return blackIcon
        return blackIcon.copy(backgroundColor = null, backgroundColorToken = PROGRAM_SURFACE_PROMOTION_SECONDARY)
    }

    private fun isTreatment(sessionData: SessionData?): Boolean {
        val retailerSessionData = sessionData?.let { RetailerSessionData.fromSessionData(it) } ?: return false
        return settings.get(retailerSessionData, BRAND_REFINEMENT_PROMO_BANNERS_XP_261215)
    }
}
