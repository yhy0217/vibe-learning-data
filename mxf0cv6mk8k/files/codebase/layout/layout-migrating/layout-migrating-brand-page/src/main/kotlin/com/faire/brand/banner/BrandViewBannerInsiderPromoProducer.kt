package com.faire.brand.banner

import com.faire.brand.BrandMinimums
import com.faire.brand.BrandPageCondensedPromoBundle
import com.faire.brand.BrandPageInsiderModalContextSelector
import com.faire.brand.banner.produer_qualifiers.BrandPromos
import com.faire.brand.fromBrand
import com.faire.brand.fromRetailer
import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.brand.header.producer_qualifiers.ShouldShowDdpWhitelistedInfo
import com.faire.brand.promos.CondensedClientNavigationActionDisplayInfo
import com.faire.brand.promos.CondensedLinkNavigationDisplayInfo
import com.faire.brand.promos.CondensedNoActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageRetailerMilestonesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.withoutInsiderDutiesBenefits
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FIRST_ORDER_WAIVED_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_OPENING_ORDER_DISCOUNT
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey.CORE_ICON_PRIMARY
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.INSIDER_KEY
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.UNPAID
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.RELEVANT_RETAILER_MILESTONES
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310
import com.faire.retailers.insider.fromRetailer
import com.faire.settings.BrandViewSetting.BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.orEmpty
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_60 as INSIDER_ICON_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_TINT_60 as INSIDER_BACKGROUND_COLOR

private val BENEFIT_TYPES_ALLOWED_FOR_INSIDER_PROMO_IN_UPDATED_HEADER_BANNER = setOf(
    INSIDER_DISCOUNT_BPS,
    INSIDER_OPENING_ORDER_DISCOUNT,
    INSIDER_FIRST_ORDER_WAIVED_THRESHOLD,
)

private val INSIDER_ICON = FaireIcon(
    type = INSIDER_KEY,
    colorToken = INSIDER_ICON_COLOR,
)

private val INSIDER_ICON_WITH_BACKGROUND = INSIDER_ICON.copy(backgroundColorToken = INSIDER_BACKGROUND_COLOR)

private val PALETTE_SWAP_INSIDER_ICON_WITH_BACKGROUND = INSIDER_ICON_WITH_BACKGROUND.copy(colorToken = CORE_ICON_PRIMARY)

private val logger: Logger = Logger.getLogger(ProductArea.BRAND_PAGE)

/**
 * Prices the insider label with the brand minimum computed from the [Retailer]'s `orderMinimumOverrides`, so a brand
 * the retailer has an override for only shows its zero minimum when the [Retailer] carries the viewer's overrides.
 *
 * The milestones come from [BrandPageRetailerMilestonesFetcher.getRetailerMilestones], and the label builder only
 * reads the milestone type and `createdAt`.
 */
@Singleton
class BrandViewBannerInsiderPromoProducer @Inject internal constructor(
    private val settings: Settings,
    private val insiderMembershipStateService: CoreInsiderMembershipStateService,
    private val milestonesFetcher: BrandPageRetailerMilestonesFetcher,
    private val brandMinimums: BrandMinimums,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder,
    private val brandPageInsiderModalContextSelector: BrandPageInsiderModalContextSelector,
) : Producer {

    @Produces
    fun produce(
        sessionData: SessionData,
        retailer: Retailer?,
        brand: Brand,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
        promoBundle: BrandPageCondensedPromoBundle,
        @BrandPromos brandPromos: List<PromoDisplayInfo>,
        @ShouldShowDdpWhitelistedInfo shouldShowDdpWhitelistedInfo: Boolean,
        @IsFbfBenefitsRetailer isFbfBenefitsRetailer: Boolean,
    ): PromoDisplayInfo? {
        if (promoBundle.suppressInsiderCard) return null

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        val brandToken = brand.token!!.toToken<BRAND>()

        return if (!brandPromos.any { it.type == INSIDER_UPSELL_LABEL }) {
            val effectiveMembershipBenefits = if (shouldShowDdpWhitelistedInfo) {
                applicableMembershipBenefits?.withoutInsiderDutiesBenefits()
            } else {
                applicableMembershipBenefits
            }
            val insiderBrandBenefits = effectiveMembershipBenefits
                ?.let { mapOf(brandToken to it) }
                .orEmpty()

            val insiderLabel = generateInsiderLabel(
                brand = brand,
                retailer = retailer,
                sessionData = sessionData,
                insiderBrandBenefits = insiderBrandBenefits,
                retailerSessionData = retailerSessionData,
            )

            val isUnpaidWithRevamp = when {
                retailer != null && retailerSessionData != null &&
                    settings.get(retailerSessionData, INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310) -> {
                    insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) == UNPAID
                }
                else -> false
            }

            convertInsiderEligibilityLabelToPromoDisplayInfo(
                label = insiderLabel,
                isUnpaidWithRevamp = isUnpaidWithRevamp,
                retailerSessionData = retailerSessionData,
                insiderModalContext = brandPageInsiderModalContextSelector.getBrandPageInsiderModalContext(
                    brand = brand,
                    isFbfBenefitsRetailer = isFbfBenefitsRetailer,
                ),
            )
        } else {
            null
        }
    }

    private fun generateInsiderLabel(
        brand: Brand,
        retailer: Retailer?,
        sessionData: SessionData,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        retailerSessionData: RetailerSessionData?,
    ): InsiderLabel? {
        val insiderRetailer = retailer?.let {
            InsiderBenefitServiceRetailer.fromRetailer(it)
        } ?: return null

        val brandToken = brand.token!!.toToken<BRAND>()

        if (shouldFilterInsiderPromosForUpdatedBanner(retailerSessionData, insiderBrandBenefits[brandToken])) return null

        val retailerMilestones = sessionData.userToken?.let { userToken ->
            milestonesFetcher.getRetailerMilestones(userToken, RELEVANT_RETAILER_MILESTONES)
        } ?: listOf()

        val brandMinimum = brandMinimums.getEffectiveBrandMinimum(
            retailer = BrandMinimums.BrandMinimumsRetailer.fromRetailer(retailer),
            brand = BrandMinimums.BrandMinimumsBrand.fromBrand(brand),
            currencyUnit = userSessionCurrencyProvider.get(),
        )

        return insiderBrandLabelBuilder.getBrandPageHeaderLabels(
            retailer = insiderRetailer,
            insiderBrandBenefits = insiderBrandBenefits,
            minimumsByBrand = mapOf(brandToken to brandMinimum),
            retailerMilestones = retailerMilestones,
        )[brandToken]?.insiderLabel
    }

    private fun shouldFilterInsiderPromosForUpdatedBanner(
        retailerSessionData: RetailerSessionData?,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
    ): Boolean {
        return retailerSessionData != null &&
            applicableMembershipBenefits != null &&
            applicableMembershipBenefits.benefits.none { it in BENEFIT_TYPES_ALLOWED_FOR_INSIDER_PROMO_IN_UPDATED_HEADER_BANNER } &&
            settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310)
    }

    private fun resolveInsiderIcon(retailerSessionData: RetailerSessionData?): FaireIcon {
        val isPaletteSwapEnabled =
            retailerSessionData != null && settings.get(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202)
        return if (isPaletteSwapEnabled) PALETTE_SWAP_INSIDER_ICON_WITH_BACKGROUND else INSIDER_ICON_WITH_BACKGROUND
    }

    private fun convertInsiderEligibilityLabelToPromoDisplayInfo(
        label: InsiderLabel?,
        isUnpaidWithRevamp: Boolean,
        retailerSessionData: RetailerSessionData?,
        insiderModalContext: InsiderModalContext,
    ): PromoDisplayInfo? {
        if (label == null) return null

        val title = label.title ?: label.text
        if (title == null) {
            logger.warn("Received non-convertible InsiderLabel: $label")
            return null
        }

        val icon = resolveInsiderIcon(retailerSessionData)
        val ctaText = label.ctaText ?: label.tooltipCtaText
        val ctaLink = label.ctaLink

        /**
         * Sending a link and text is gated by UNPAID state due to the INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310
         * experiment, which needs CondensedLinkNavigationDisplayInfo's response to make the cta link backend driven.
         * Otherwise, insider messaging with CTA text/link converts to DeferredToClientAction.
         */
        return when {
            ctaText != null && ctaLink != null && isUnpaidWithRevamp -> CondensedLinkNavigationDisplayInfo(
                title = title,
                icon = icon,
                type = INSIDER_UPSELL_LABEL,
                ctaText = ctaText,
                ctaLink = ctaLink,
            )
            ctaText != null -> CondensedClientNavigationActionDisplayInfo.insiderEligible(
                title = title,
                icon = icon,
                type = INSIDER_ELIGIBLE,
                ctaText = ctaText,
                insiderModalContext = insiderModalContext,
            )
            else -> CondensedNoActionDisplayInfo(
                title = title,
                icon = icon,
                type = INSIDER_ELIGIBLE,
            )
        }
    }
}
