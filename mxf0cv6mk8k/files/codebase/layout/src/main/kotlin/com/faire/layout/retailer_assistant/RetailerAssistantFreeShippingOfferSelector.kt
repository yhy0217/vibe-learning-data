package com.faire.layout.retailer_assistant

import com.faire.brand.promos.FaireFundedPromo
import com.faire.core.money.isNonZero
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.core.protos.hasAnyFreeShipping
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.shipments.BrandOrderFreeShippingReasons
import com.faire.shipments.FreeShippingService

internal object RetailerAssistantFreeShippingOfferSelector {
    data class BrandPromoBannerTier(
        val freeShipping: Boolean,
        val freeShippingMinimum: FaireMoney?,
    )

    fun brandPromoOffer(tiers: List<BrandPromoBannerTier>): FreeShippingOffer? {
        val freeShippingTiers = tiers.filter { it.freeShipping }
        if (freeShippingTiers.isEmpty()) return null
        if (freeShippingTiers.any { it.freeShippingMinimum?.isNonZero() != true }) {
            return FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT)
        }

        val lowestMinimum = freeShippingTiers.mapNotNull { it.freeShippingMinimum }
            .minWithOrNull(compareBy { it.amountCents })
        return FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = lowestMinimum)
    }

    fun faireFundedOffer(faireFundedPromo: FaireFundedPromo?): FreeShippingOffer? {
        return faireFundedPromo?.takeIf { it.freeShipping }?.let { promo ->
            FreeShippingOffer(
                reason = FreeShippingService.convertFaireFundedPromoToFreeShippingReason(promo) ?: FreeShippingReason.UNKNOWN,
            )
        }
    }

    fun isInsiderFreeShippingReason(reason: FreeShippingReason?): Boolean {
        return reason in BrandOrderFreeShippingReasons.INSIDER_FREE_SHIPPING_REASONS
    }

    fun thresholdOffer(reason: FreeShippingReason, threshold: FaireMoney?): FreeShippingOffer {
        return FreeShippingOffer(reason = reason, threshold = threshold?.takeIf { it.isNonZero() })
    }

    fun hasInsiderFreeShippingOffer(insiderBenefits: InsiderBrandBenefits?): Boolean {
        return insiderBenefits?.applicableMembershipBenefits?.hasAnyFreeShipping() == true ||
            isInsiderFreeShippingReason(insiderBenefits?.detailedFreeShippingReason?.reason)
    }

    /**
     * The style of the Insider banner `CoreInsiderBrandLabelBuilder.buildPdpInsiderBanner` would build, without
     * building its copy: PROMO for the web verbose label, REGULAR for the universal banner.
     */
    fun insiderPdpBannerStyle(
        retailer: Retailer,
        insiderMembershipState: InsiderMembershipState,
        insiderBenefits: ApplicableMembershipBenefits?,
        isMobileApp: Boolean,
        isMobileWeb: Boolean,
    ): Style? {
        if (retailer.hasActiveInsiderMembership() || insiderBenefits?.hasAnyFreeShipping() != true) return null
        val isWeb = !isMobileApp && !isMobileWeb
        return when (insiderMembershipState) {
            InsiderMembershipState.ELIGIBLE,
            InsiderMembershipState.CHURNED,
            InsiderMembershipState.PAUSED,
            -> if (isWeb && insiderBenefits.openingOrderDiscountBps != null) Style.PROMO else Style.REGULAR
            InsiderMembershipState.ACTIVE,
            InsiderMembershipState.UNPAID,
            -> when {
                isWeb -> Style.PROMO
                isMobileApp -> Style.REGULAR
                else -> null
            }
            InsiderMembershipState.NOT_ELIGIBLE -> null
        }
    }
}
