@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.brand.BrandViewExclusivityData
import com.faire.brand.banner.produer_qualifiers.BrandPromos
import com.faire.brand.banner.produer_qualifiers.BrandSamples
import com.faire.brand.banner.produer_qualifiers.BrandSpecificFaireCredits
import com.faire.brand.banner.produer_qualifiers.DdpPromo
import com.faire.brand.banner.produer_qualifiers.FaireSource
import com.faire.brand.banner.produer_qualifiers.InsiderPromo
import com.faire.brand.banner.produer_qualifiers.NextOrderReturnEligible
import com.faire.brand.banner.produer_qualifiers.UniversalTermsPromo
import com.faire.brand.banner.produer_qualifiers.VolumePricing
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_CREDIT
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_LIVE_PROMOTION_EVENT
import com.faire.proto.data.PromoDisplayText.PromoType.VOLUME_PRICING
import com.faire.proximity_insight.ProximityInsightBannerVisibilityResolver
import com.faire.proximity_insight.ProximityInsightDecision
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewBannerPromoDisplayTextsProducer @Inject internal constructor(
    private val proximityInsightBannerVisibilityResolver: ProximityInsightBannerVisibilityResolver,
) : Producer {
    /**
     * The exclusivity card is dropped here rather than withheld at the source so that resolving
     * [proximityInsightDecision] overlaps the exclusivity lookup instead of blocking it, and so that the arm is only
     * read for a viewer who actually has a card to lose.
     *
     * Dropping on the proximity insight banner alone, without re-checking the exclusivity state, is safe because a
     * firing decision only ever meets the "exclusivity available" card: the gate suppresses the decision outright for
     * a viewer whose exclusivity slot is taken, which covers every other state that builds a card.
     */
    @Produces
    fun produce(
        @VolumePricing volumePricing: PromoDisplayInfo?,
        @BrandSpecificFaireCredits brandSpecificFaireCredits: PromoDisplayInfo?,
        @FaireSource faireSourceBanner: PromoDisplayInfo?,
        @DdpPromo ddpPromo: PromoDisplayInfo?,
        @NextOrderReturnEligible nextOrderReturnEligible: PromoDisplayInfo?,
        @BrandPromos brandPromos: List<PromoDisplayInfo>,
        @BrandSamples brandSamples: PromoDisplayInfo?,
        @InsiderPromo insiderPromo: PromoDisplayInfo?,
        @UniversalTermsPromo universalTermsPromo: PromoDisplayInfo?,
        exclusivityData: BrandViewExclusivityData?,
        proximityInsightDecision: ProximityInsightDecision,
        sessionData: SessionData,
    ): List<PromoDisplayText> {
        val allPromoDisplayResults = reorderBrandPromoDisplayInfos(
            promoDisplayInfos = listOfNotNull(
                faireSourceBanner,
                ddpPromo,
                volumePricing,
                brandSpecificFaireCredits,
                *brandPromos.toTypedArray(),
                nextOrderReturnEligible,
            ),
            samplesDisplayText = brandSamples,
            eligibleInsiderPromoCard = insiderPromo,
            universalTermsPromoCard = universalTermsPromo,
            exclusivityPromoCard = exclusivityData?.promoCard?.takeUnless {
                proximityInsightBannerVisibilityResolver.shouldShowBanner(proximityInsightDecision, sessionData)
            },
        )

        return allPromoDisplayResults.map { it.toPromoDisplayText() }
    }
}

private fun reorderBrandPromoDisplayInfos(
    promoDisplayInfos: List<PromoDisplayInfo>,
    samplesDisplayText: PromoDisplayInfo?,
    eligibleInsiderPromoCard: PromoDisplayInfo?,
    universalTermsPromoCard: PromoDisplayInfo?,
    exclusivityPromoCard: PromoDisplayInfo?,
): List<PromoDisplayInfo> {
    val marketPromos = mutableListOf<PromoDisplayInfo>()
    val otherPromos = mutableListOf<PromoDisplayInfo>()
    val volumePricingPromos = mutableListOf<PromoDisplayInfo>()
    val brandSpecificFaireCreditPromos = mutableListOf<PromoDisplayInfo>()

    for (promo in promoDisplayInfos) {
        if (promo.type == FAIRE_LIVE_PROMOTION_EVENT) {
            marketPromos.add(promo)
        } else if (promo.type == VOLUME_PRICING) {
            volumePricingPromos.add(promo)
        } else if (promo.type == FAIRE_CREDIT) {
            brandSpecificFaireCreditPromos.add(promo)
        } else {
            otherPromos.add(promo)
        }
    }

    return marketPromos +
        listOfNotNull(volumePricingPromos.firstOrNull()) +
        listOfNotNull(brandSpecificFaireCreditPromos.firstOrNull()) +
        otherPromos +
        listOfNotNull(samplesDisplayText, eligibleInsiderPromoCard, universalTermsPromoCard, exclusivityPromoCard)
}
