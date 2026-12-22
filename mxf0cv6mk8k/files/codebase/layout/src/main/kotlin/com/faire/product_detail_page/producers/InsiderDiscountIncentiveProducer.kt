package com.faire.product_detail_page.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToPercentageLong
import com.faire.common.toToken
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.core.protos.hasAnyFreeShipping
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.InsiderIncentiveBadgeLabel
import com.faire.product_detail_page.producers.qualifiers.ProductHeaderTagBadgeRetailer
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the localized "{X}% off" label for the PDP promo header-tag badge, or null when the retailer is
 * not an active Insider member or the brand grants no Insider percentage discount.
 *
 * Two discounts can drive the label: the membership %-off discount ([INSIDER_DISCOUNT_BPS]) and the
 * opening-order (first-order) discount. We mirror the product/brand tile badge so the PDP no longer drops a
 * discount the tile shows.
 *
 * This is the lowest-priority promo: the header-tag badge producer only falls back to it when no Faire
 * Direct incentive, market promo, or simple promo banner applies. Gated on the redesign setting so the
 * benefit fetch is skipped for control traffic that would discard the result.
 *
 * [Retailer] is a reconstruction from the replica, so it carries only the latest membership. Both calls made here
 * tolerate that: [hasActiveInsiderMembership] reads `type`/`active`, and `getBenefitsByBrand` narrows to
 * `InsiderBenefitServiceRetailer`, which reads the latest membership's version, state and benefit. Anything routed
 * through `leanInsiderMemberships()` would additionally require every membership field to be non-null, so prefer
 * these narrower entry points over adding such a call here.
 *
 * That reconstruction is the endpoint snapshot passed as [ProductHeaderTagBadgeRetailer], not the later
 * unqualified `Retailer?` produced by the nested exclusivity graph. Same token, different snapshot.
 */
@Singleton
internal class InsiderDiscountIncentiveProducer @Inject constructor(
    private val coreInsiderBenefitService: CoreInsiderBenefitService,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : Producer {
    @Produces
    @InsiderIncentiveBadgeLabel
    fun produce(
        @ProductHeaderTagBadgeRetailer retailer: Retailer?,
        brand: Brand,
        sessionData: SessionData,
    ): String? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        if (!PdpInfoHierarchyRedesignGate.isAboveTheFoldEnabled(settings, retailerSessionData)) return null

        // Active members only: the Insider discount is a membership perk, not a sign-up nudge.
        if (retailer == null || !retailer.hasActiveInsiderMembership()) return null

        val brandToken = brand.token!!.toToken<BRAND>()
        val benefits = runCatching { coreInsiderBenefitService.getBenefitsByBrand(retailer, setOf(brand)) }
            .getOrNull()
            ?.get(brandToken)
            ?: return null

        val discountPercentage = resolveDiscountPercentage(benefits) ?: return null

        return stringTranslator.get("pdp.header_tag.insider_incentive", discountPercentage.toString())
    }

    /**
     * The membership %-off discount takes priority over the opening-order discount because it applies to every
     * order, not just the first one from the brand.
     */
    private fun resolveDiscountPercentage(benefits: ApplicableMembershipBenefits): Long? {
        // INSIDER_DISCOUNT_BPS is added by the benefit service only when the brand grants a positive,
        // local-eligible percentage discount, so the benefit flag is the precise signal.
        val membershipDiscount = benefits.discountPercentage
            ?.takeIf { INSIDER_DISCOUNT_BPS in benefits.benefits && it > 0 }
        if (membershipDiscount != null) return membershipDiscount.toLong()

        // Any Insider free shipping already shows in the shipping row, so this badge must not repeat it.
        // bps→percent truncates toward zero, so require a positive whole percentage to avoid a "0% off" badge.
        val openingOrderPercent = benefits.openingOrderDiscountBps?.toLong()?.bpsToPercentageLong()?.takeIf { it > 0 }
        if (openingOrderPercent != null && shouldShowOpeningOrderDiscount(benefits)) {
            return openingOrderPercent
        }

        return null
    }

    private fun shouldShowOpeningOrderDiscount(benefits: ApplicableMembershipBenefits): Boolean {
        return benefits.hasAnyFreeShipping()
    }
}
