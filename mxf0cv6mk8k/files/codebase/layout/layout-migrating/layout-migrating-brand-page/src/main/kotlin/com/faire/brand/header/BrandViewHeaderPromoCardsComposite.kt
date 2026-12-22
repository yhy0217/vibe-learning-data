package com.faire.brand.header

import com.faire.brand.BrandPageFreeShippingData
import com.faire.brand.banner.BrandViewBannerBrandPromoProducer
import com.faire.brand.banner.BrandViewBannerBrandSpecificFaireCreditsPromoProducer
import com.faire.brand.banner.BrandViewBannerCondensedPromoBundleProducer
import com.faire.brand.banner.BrandViewBannerDdpPromoProducer
import com.faire.brand.banner.BrandViewBannerFaireSourceProducer
import com.faire.brand.banner.BrandViewBannerInsiderPromoProducer
import com.faire.brand.banner.BrandViewBannerNextOrderReturnEligibleProducer
import com.faire.brand.banner.BrandViewBannerPromoDisplayTextsProducer
import com.faire.brand.banner.BrandViewBannerSamplesPromoProducer
import com.faire.brand.banner.BrandViewBannerVolumePricingProducer
import com.faire.brand.banner.produer_qualifiers.BrandPromos
import com.faire.brand.banner.produer_qualifiers.BrandSamples
import com.faire.brand.banner.produer_qualifiers.BrandSpecificFaireCredits
import com.faire.brand.banner.produer_qualifiers.DdpPromo
import com.faire.brand.banner.produer_qualifiers.FaireSource
import com.faire.brand.banner.produer_qualifiers.InsiderPromo
import com.faire.brand.banner.produer_qualifiers.NextOrderReturnEligible
import com.faire.brand.banner.produer_qualifiers.UniversalTermsPromo
import com.faire.brand.banner.produer_qualifiers.VolumePricing
import com.faire.brand.exclusivity.BrandPageExclusivityDataProducer
import com.faire.brand.exclusivity.BrandPageExclusivityInfo
import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.brand.header.producer_qualifiers.ShouldShowDdpWhitelistedInfo
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.Retailer
import com.faire.proximity_insight.ProximityInsightDecision

/**
 * The promo cards of the brand page header.
 *
 * Four promo-card inputs come from the enclosing graph rather than from this composite:
 * - [volumePricing], from [BrandViewBannerVolumePricingProducer], which the enclosing graph lists because the /banner
 *   graph lists it too.
 * - [universalTermsPromo], from [com.faire.brand.banner.BrandViewBannerUniversalTermsProducer], which the enclosing
 *   graph lists.
 * - [exclusivityInfo], the viewer's exclusivity relationship with the brand. This composite builds the exclusivity
 *   card from it with [BrandPageExclusivityDataProducer].
 * - [proximityInsightDecision], which each header graph resolves for its own surface.
 */
@Dependency(BrandPageExclusivityDataProducer::class)
@Dependency(BrandViewBannerBrandPromoProducer::class, BrandPromos::class)
@Dependency(BrandViewBannerBrandSpecificFaireCreditsPromoProducer::class, BrandSpecificFaireCredits::class)
@Dependency(BrandViewBannerCondensedPromoBundleProducer::class)
@Dependency(BrandViewBannerDdpPromoProducer::class, DdpPromo::class)
@Dependency(BrandViewBannerFaireSourceProducer::class, FaireSource::class)
@Dependency(BrandViewBannerInsiderPromoProducer::class, InsiderPromo::class)
@Dependency(BrandViewBannerNextOrderReturnEligibleProducer::class, NextOrderReturnEligible::class)
@Dependency(BrandViewBannerPromoDisplayTextsProducer::class)
@Dependency(BrandViewBannerSamplesPromoProducer::class, BrandSamples::class)
interface BrandViewHeaderPromoCardsComposite : Producer {
    @Produces
    fun produces(
        brandToken: Token<BRAND>,
        brand: Brand,
        retailer: Retailer?,
        sessionData: SessionData,
        @IsFbfBenefitsRetailer isFbfBenefitsRetailer: Boolean,
        freeShippingData: BrandPageFreeShippingData,
        faireFundedPromos: List<FaireFundedPromo>,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
        @ShouldShowDdpWhitelistedInfo shouldShowDdpWhitelistedInfo: Boolean,
        @VolumePricing volumePricing: PromoDisplayInfo?,
        @UniversalTermsPromo universalTermsPromo: PromoDisplayInfo?,
        exclusivityInfo: BrandPageExclusivityInfo?,
        proximityInsightDecision: ProximityInsightDecision,
    ): List<PromoDisplayText>
}
