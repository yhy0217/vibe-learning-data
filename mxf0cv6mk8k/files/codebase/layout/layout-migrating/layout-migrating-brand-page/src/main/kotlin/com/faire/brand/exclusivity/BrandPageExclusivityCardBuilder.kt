package com.faire.brand.exclusivity

import com.faire.brand.BrandViewExclusivityData
import com.faire.brand.promos.CondensedClientNavigationActionDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.localization.StringTranslator
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val EXCLUSIVITY_PROMO_CARD_ICON = FaireIcon(
    type = FaireIcon.Type.EXCLUSIVITY,
    colorToken = ColorTokenKey.DECORATIVE_ICON_30,
    backgroundColorToken = ColorTokenKey.DECORATIVE_TINT_30,
)

@Singleton
class BrandPageExclusivityCardBuilder @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val exclusivityActionDisplayInfoStringGenerator: ExclusivityActionDisplayInfoStringGenerator,
) {
    fun build(
        info: BrandPageExclusivityInfo,
        brandToken: Token<BRAND>,
        isMobile: Boolean,
    ): BrandViewExclusivityData? {
        val exclusivityLandingPage = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .exclusivityLandingPage(brandToken)
            .toString()

        return when (val state = info.toCardState()) {
            is ExclusivityState.NotAvailable -> null
            is ExclusivityState.Available -> buildAvailableExclusivityData()
            is ExclusivityState.Active -> buildActiveExclusivityData(
                brandToken = brandToken,
                exclusivityLandingPage = exclusivityLandingPage,
                isMobile = isMobile,
                state = state,
            )
            is ExclusivityState.Requested -> buildActiveExclusivityRequestData(
                exclusivityLandingPage = exclusivityLandingPage,
                state = state,
            )
            is ExclusivityState.Unsettled -> buildUnsettledExclusivityData(
                brandToken = brandToken,
                exclusivityLandingPage = exclusivityLandingPage,
                isMobile = isMobile,
                state = state,
            )
        }
    }

    private fun buildAvailableExclusivityData(): BrandViewExclusivityData {
        val promoCard = CondensedClientNavigationActionDisplayInfo.exclusivity(
            title = stringTranslator.get("brand_view.promo.exclusivity.available.title"),
            ctaText = stringTranslator.get("brand_view.promo.cta.learn_more"),
            type = PromoType.EXCLUSIVITY,
            icon = EXCLUSIVITY_PROMO_CARD_ICON,
            agreementToken = null,
        )

        return BrandViewExclusivityData(
            promoCard = promoCard,
            brandInfoCtaLink = null,
            brandInfoCtaText = null,
        )
    }

    private fun buildActiveExclusivityData(
        brandToken: Token<BRAND>,
        exclusivityLandingPage: String,
        isMobile: Boolean,
        state: ExclusivityState.Active,
    ): BrandViewExclusivityData {
        val ctaLink = if (isMobile) {
            exclusivityLandingPage
        } else {
            urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .brandPageWithExclusivityModal(brandToken, state.exclusivityAgreementToken)
                .toString()
        }

        val promoCard = CondensedClientNavigationActionDisplayInfo.exclusivity(
            title = exclusivityActionDisplayInfoStringGenerator.getActiveExclusivityPromoCardTitle(state),
            note = exclusivityActionDisplayInfoStringGenerator.getActiveExclusivityPromoCardNote(state),
            ctaText = stringTranslator.get("brand_view.promo.cta.see_details"),
            type = PromoType.EXCLUSIVITY,
            icon = EXCLUSIVITY_PROMO_CARD_ICON,
            agreementToken = state.exclusivityAgreementToken,
        )

        return BrandViewExclusivityData(
            promoCard = promoCard,
            brandInfoCtaLink = ctaLink,
            brandInfoCtaText = stringTranslator.get("brand_view.promo.exclusivity.cta"),
        )
    }

    private fun buildActiveExclusivityRequestData(
        exclusivityLandingPage: String,
        state: ExclusivityState.Requested,
    ): BrandViewExclusivityData {
        val promoCard = CondensedClientNavigationActionDisplayInfo.exclusivity(
            title = exclusivityActionDisplayInfoStringGenerator.getExclusivityRequestedPromoCardTitle(state),
            note = exclusivityActionDisplayInfoStringGenerator.getExclusivityRequestedPromoCardNote(state),
            ctaText = stringTranslator.get("brand_view.promo.cta.see_details"),
            type = PromoType.EXCLUSIVITY,
            icon = EXCLUSIVITY_PROMO_CARD_ICON,
            agreementToken = null,
        )

        return BrandViewExclusivityData(
            promoCard = promoCard,
            brandInfoCtaLink = exclusivityLandingPage,
            brandInfoCtaText = stringTranslator.get("brand_view.promo.exclusivity.cta"),
        )
    }

    private fun buildUnsettledExclusivityData(
        brandToken: Token<BRAND>,
        exclusivityLandingPage: String,
        isMobile: Boolean,
        state: ExclusivityState.Unsettled,
    ): BrandViewExclusivityData {
        val ctaLink = if (isMobile) {
            exclusivityLandingPage
        } else {
            urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .brandPageWithExclusivityModal(brandToken, state.exclusivityAgreementToken)
                .toString()
        }

        val promoCard = CondensedClientNavigationActionDisplayInfo.exclusivity(
            title = exclusivityActionDisplayInfoStringGenerator.getUnsettledExclusivityPromoCardTitle(state),
            ctaText = stringTranslator.get("brand_view.promo.cta.see_details"),
            type = PromoType.EXCLUSIVITY,
            icon = EXCLUSIVITY_PROMO_CARD_ICON,
            agreementToken = state.exclusivityAgreementToken,
        )

        return BrandViewExclusivityData(
            promoCard = promoCard,
            brandInfoCtaLink = ctaLink,
            brandInfoCtaText = stringTranslator.get("brand_view.promo.exclusivity.cta"),
        )
    }
}
