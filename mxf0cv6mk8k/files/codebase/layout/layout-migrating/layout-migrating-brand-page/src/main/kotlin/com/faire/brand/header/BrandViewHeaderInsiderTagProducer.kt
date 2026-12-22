package com.faire.brand.header

import com.faire.brand.BrandPageInsiderModalContextSelector
import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.brand.header.producer_qualifiers.ShouldShowDdpWhitelistedInfo
import com.faire.brand.promos.toAnalyticsIdentifier
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.core.protos.getEffectiveThresholdAmount
import com.faire.core.protos.hasAnyFreeDuties
import com.faire.core.protos.hasAnyFreeShipping
import com.faire.core.protos.hasThresholdFreeShipping
import com.faire.core.protos.withoutInsiderDutiesBenefits
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_60
import com.faire.proto.data.ColorTokenKey.DECORATIVE_TINT_60
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.INSIDER_KEY
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.PromoDisplayText.CtaNavigationAction
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction
import com.faire.proto.data.Retailer
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val INSIDER_KEY_ICON = FaireIcon(
    type = INSIDER_KEY,
    colorToken = DECORATIVE_ICON_60,
    backgroundColorToken = DECORATIVE_TINT_60,
)

private val INSIDER_SURFACE_PRIMARY = DECORATIVE_TINT_60

private data class InsiderTagContent(
    val message: String?,
    val ctaText: String?,
    val ctaNavigationAction: CtaNavigationAction,
    val analyticsIdentifier: String,
)

@Singleton
class BrandViewHeaderInsiderTagProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val insiderMembershipStateService: CoreInsiderMembershipStateService,
    private val coreInsiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder,
    private val brandPageInsiderModalContextSelector: BrandPageInsiderModalContextSelector,
) : Producer {
    @Produces
    fun produce(
        retailer: Retailer?,
        brand: Brand,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
        effectiveBrandMinimum: FaireMoney,
        @ShouldShowDdpWhitelistedInfo shouldShowDdpWhitelistedInfo: Boolean,
        @IsFbfBenefitsRetailer isFbfBenefitsRetailer: Boolean,
    ): HeaderTag? {
        if (retailer == null) return null
        if (applicableMembershipBenefits == null) return null

        val retailerInsiderMembershipState = insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer)

        val effectiveMembershipBenefits = if (shouldShowDdpWhitelistedInfo) {
            applicableMembershipBenefits.withoutInsiderDutiesBenefits()
        } else {
            applicableMembershipBenefits
        }

        val hasFreeShipping = effectiveMembershipBenefits.hasAnyFreeShipping()
        val hasFreeDuties = effectiveMembershipBenefits.hasAnyFreeDuties()

        val freeShippingThreshold = getFormattedFreeShippingThreshold(effectiveMembershipBenefits, effectiveBrandMinimum)

        val (message, ctaText, ctaNavigationAction, analyticsIdentifier) = when (retailerInsiderMembershipState) {
            Retailer.InsiderMembershipState.CHURNED,
            Retailer.InsiderMembershipState.UNPAID,
            Retailer.InsiderMembershipState.PAUSED,
            Retailer.InsiderMembershipState.ELIGIBLE,
            -> {
                val eligibleMessage = getEligibleMessage(
                    hasFreeShipping = hasFreeShipping,
                    hasFreeDuties = hasFreeDuties,
                    freeShippingThreshold = freeShippingThreshold,
                )
                InsiderTagContent(
                    message = eligibleMessage,
                    ctaText = stringTranslator.get("brand_view.header.tag.insider.cta_text"),
                    ctaNavigationAction = getEligibleCta(
                        insiderModalContext = brandPageInsiderModalContextSelector.getBrandPageInsiderModalContext(
                            brand = brand,
                            isFbfBenefitsRetailer = isFbfBenefitsRetailer,
                        ),
                    ),
                    analyticsIdentifier = PromoDisplayText.PromoType.INSIDER_ELIGIBLE.toAnalyticsIdentifier(),
                )
            }
            Retailer.InsiderMembershipState.ACTIVE -> {
                val activeMessage = getActiveMessage(
                    hasFreeShipping = hasFreeShipping,
                    hasFreeDuties = hasFreeDuties,
                    freeShippingThreshold = freeShippingThreshold,
                )
                val activeCta = getActiveCta(
                    hasFreeShipping = hasFreeShipping,
                    hasFreeDuties = hasFreeDuties,
                    freeShippingThreshold = freeShippingThreshold,
                    brandName = brand.name!!,
                )
                InsiderTagContent(
                    message = activeMessage,
                    ctaText = null,
                    ctaNavigationAction = activeCta,
                    analyticsIdentifier = PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL.toAnalyticsIdentifier(),
                )
            }
            Retailer.InsiderMembershipState.NOT_ELIGIBLE -> return null
        }

        if (message == null) return null

        return HeaderTag(
            label = message,
            icon = INSIDER_KEY_ICON,
            ctaText = ctaText,
            ctaNavigationAction = ctaNavigationAction,
            backgroundColor = INSIDER_SURFACE_PRIMARY,
            analyticsIdentifier = analyticsIdentifier,
        )
    }

    private fun getEligibleMessage(
        hasFreeShipping: Boolean,
        hasFreeDuties: Boolean,
        freeShippingThreshold: String?,
    ): String? {
        return when {
            freeShippingThreshold != null && hasFreeDuties -> stringTranslator.get(
                "brand_view.header.tag.insider.insider_free_shipping_and_duties_threshold_eligible",
                freeShippingThreshold,
            )
            freeShippingThreshold != null -> stringTranslator.get(
                "brand_view.header.tag.insider.insider_free_shipping_threshold_eligible",
                freeShippingThreshold,
            )
            hasFreeDuties && hasFreeShipping -> stringTranslator.get(
                "brand_view.header.tag.insider.insider_free_shipping_and_duties_eligible",
            )
            hasFreeShipping -> stringTranslator.get(
                "brand_view.header.tag.insider.insider_free_shipping_eligible",
            )
            else -> null
        }
    }

    private fun getActiveMessage(
        hasFreeShipping: Boolean,
        hasFreeDuties: Boolean,
        freeShippingThreshold: String?,
    ): String? {
        return when {
            freeShippingThreshold != null && hasFreeDuties -> stringTranslator.get(
                "brand_view.header.tag.insider.insider_free_shipping_and_duties_threshold_active",
                freeShippingThreshold,
            )
            freeShippingThreshold != null -> stringTranslator.get(
                "brand_view.header.tag.insider.insider_free_shipping_threshold_active",
                freeShippingThreshold,
            )
            hasFreeDuties && hasFreeShipping -> stringTranslator.get(
                "brand_view.header.tag.insider.insider_free_shipping_and_duties_active",
            )
            hasFreeShipping -> stringTranslator.get(
                "brand_view.header.tag.insider.insider_free_shipping_active",
            )
            else -> null
        }
    }

    private fun getActiveCta(
        hasFreeShipping: Boolean,
        hasFreeDuties: Boolean,
        freeShippingThreshold: String?,
        brandName: String,
    ): CtaNavigationAction {
        val title = getActiveMessage(hasFreeShipping, hasFreeDuties, freeShippingThreshold)

        val description = when {
            freeShippingThreshold != null && hasFreeDuties -> stringTranslator.get(
                "brand_page.insider_verbose_banner.free_duties.brand_name.threshold_description",
                freeShippingThreshold,
                brandName,
            )
            freeShippingThreshold != null -> stringTranslator.get(
                "brand_page.insider_verbose_banner.brand_name.threshold_description",
                freeShippingThreshold,
                brandName,
            )
            hasFreeShipping -> stringTranslator.get("brand_page.insider_verbose_banner.brand_name.description", brandName)
            else -> null
        }

        return CtaNavigationAction(
            openModalAction = PromoDisplayText.OpenModalAction(
                modalInfo = PromoDisplayText.PromoModalInfo(
                    title = title,
                    description = description,
                    icon = INSIDER_KEY_ICON,
                ),
            ),
        )
    }

    private fun getEligibleCta(insiderModalContext: InsiderModalContext): CtaNavigationAction {
        return CtaNavigationAction(
            deferredToClientAction = DeferredToClientAction(
                insiderEligibleMetaData = DeferredToClientAction.InsiderEligibleMetaData(
                    insiderModalContext = insiderModalContext,
                ),
            ),
        )
    }

    private fun getFormattedFreeShippingThreshold(
        applicableMembershipBenefits: ApplicableMembershipBenefits,
        brandMinimum: FaireMoney,
    ): String? {
        if (!applicableMembershipBenefits.hasThresholdFreeShipping()) return null
        val thresholdAmount = applicableMembershipBenefits.getEffectiveThresholdAmount() ?: return null
        if (!coreInsiderBrandLabelBuilder.hasThresholdGreaterThanBrandMinimum(thresholdAmount, brandMinimum)) return null

        return moneyFormatter.format(thresholdAmount, showCents = MoneyFormatter.ShowCents.NONZERO)
    }
}
