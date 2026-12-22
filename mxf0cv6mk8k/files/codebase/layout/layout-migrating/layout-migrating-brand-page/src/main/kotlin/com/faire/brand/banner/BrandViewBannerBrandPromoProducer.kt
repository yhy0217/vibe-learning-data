@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.brand.BrandPageCondensedPromoBundle
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.UNPAID
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.CoreInsiderMembershipStateService.Companion.ELIGIBLE_INSIDER_UPSELL_BANNER_MEMBERSHIP_STATES
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewBannerBrandPromoProducer @Inject internal constructor(
    private val settings: Settings,
    private val insiderMembershipStateService: CoreInsiderMembershipStateService,
) : Producer {

    @Produces
    fun produce(
        sessionData: SessionData,
        retailer: Retailer?,
        promoBundle: BrandPageCondensedPromoBundle,
    ): List<PromoDisplayInfo> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)

        val brandPromoDisplayData = promoBundle.condensedResults

        val membershipState = retailer?.let { insiderMembershipStateService.getInsiderMembershipStateForRetailer(it) }
        val isUnpaidWithRevamp = membershipState == UNPAID &&
            retailerSessionData != null &&
            settings.get(retailerSessionData, INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310)

        val eligibleForUpsellBanner = (membershipState != null && membershipState in ELIGIBLE_INSIDER_UPSELL_BANNER_MEMBERSHIP_STATES) ||
            isUnpaidWithRevamp

        val brandPromos = brandPromoDisplayData.promoDisplayInfos.filterNot { promoDisplayInfo ->
            isSupersededByEligibleUpsellBanner(promoDisplayInfo, eligibleForUpsellBanner) ||
                isSuppressedInsiderPromo(promoDisplayInfo, promoBundle)
        }

        if (retailerSessionData != null && brandPromos.any { it.hasPaletteSwapPromoCardIcon }) {
            settings.getAndRecordAssignment(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202)
        }

        return brandPromos
    }

    private fun isSupersededByEligibleUpsellBanner(
        promoDisplayInfo: PromoDisplayInfo,
        eligibleForUpsellBanner: Boolean,
    ): Boolean {
        return eligibleForUpsellBanner && promoDisplayInfo.type == INSIDER_UPSELL_LABEL
    }

    private fun isSuppressedInsiderPromo(
        promoDisplayInfo: PromoDisplayInfo,
        promoBundle: BrandPageCondensedPromoBundle,
    ): Boolean {
        return promoBundle.suppressInsiderCard &&
            (promoDisplayInfo.type == INSIDER_UPSELL_LABEL || promoDisplayInfo.type == INSIDER_ELIGIBLE)
    }
}
