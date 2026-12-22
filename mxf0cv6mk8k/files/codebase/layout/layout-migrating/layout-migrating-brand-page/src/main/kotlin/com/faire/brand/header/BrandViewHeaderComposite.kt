package com.faire.brand.header

import com.faire.brand.exclusivity.BrandPageExclusivityInfo
import com.faire.brand.header.producer_qualifiers.CanMessageBrand
import com.faire.brand.header.producer_qualifiers.DdpTag
import com.faire.brand.header.producer_qualifiers.DisplayedBrandMinimum
import com.faire.brand.header.producer_qualifiers.ExclusivityTag
import com.faire.brand.header.producer_qualifiers.FaireSourceTag
import com.faire.brand.header.producer_qualifiers.GuaranteedFreeShippingTag
import com.faire.brand.header.producer_qualifiers.HasCurrentOrUpcomingMarketPromotion
import com.faire.brand.header.producer_qualifiers.InsiderTag
import com.faire.brand.header.producer_qualifiers.IsApparelBrand
import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.brand.header.producer_qualifiers.IsFollowing
import com.faire.brand.header.producer_qualifiers.NewTag
import com.faire.brand.header.producer_qualifiers.OrderMinimumText
import com.faire.brand.header.producer_qualifiers.SamplesTag
import com.faire.brand.header.producer_qualifiers.ShouldShowDdpWhitelistedInfo
import com.faire.brand.header.producer_qualifiers.ShowroomTag
import com.faire.brand.reviews.BrandReviewSummaryProducer
import com.faire.brand.shared.BrandSampleProgramProducer
import com.faire.brand.shared.HasPreviousOrdersProducer
import com.faire.brand.shared.IsShowroomBrandProducer
import com.faire.brand.shared.producer_qualifiers.HasPreviousOrders
import com.faire.brand.shared.producer_qualifiers.IsShowroomBrand
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionData
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import org.joda.money.CurrencyUnit

/**
 * Every producer of the `/header` response, for both header graph shapes. The enclosing graph supplies the inputs:
 * - [brandToken], [brand], [retailer], [sessionData] and [retailerToken]. The [retailer] must carry the viewer's
 *   order minimum overrides, which [EffectiveBrandMinimumProducer] and the insider producers read off it.
 * - [exclusivityInfo], the viewer's exclusivity relationship with the brand, or null when they see no exclusivity.
 * - [shippingDetails] and [shouldShowDdpWhitelistedInfo].
 * - [currencyUnit], the session user's currency, which the order minimum text formats the minimum in.
 * - [promoDisplayTexts], so one composite serves both header shapes: the graph that serves the promo cards in the
 *   header supplies [BrandViewHeaderPromoCardsComposite], and the graph that does not supplies
 *   [EmptyPromoDisplayTextsProducer].
 *
 * The promo cards composite takes several of this composite's outputs as its own inputs, so the enclosing graph, which
 * lists both, is what connects them.
 */
@Dependency(BrandOrderMinimumTextProducer::class, OrderMinimumText::class)
@Dependency(BrandPageEvergreenFreeShippingDisplayInfoProducer::class)
@Dependency(BrandPageFaireFundedPromosProducer::class)
@Dependency(BrandPageFreeShippingDataProducer::class)
@Dependency(BrandReviewSummaryProducer::class)
@Dependency(BrandSampleProgramProducer::class)
@Dependency(BrandViewHeaderDdpTagProducer::class, DdpTag::class)
@Dependency(BrandViewHeaderExclusivityTagProducer::class, ExclusivityTag::class)
@Dependency(BrandViewHeaderFaireSourceTagProducer::class, FaireSourceTag::class)
@Dependency(BrandViewHeaderGuaranteedFreeShippingTagProducer::class, GuaranteedFreeShippingTag::class)
@Dependency(BrandViewHeaderInsiderTagProducer::class, InsiderTag::class)
@Dependency(BrandViewHeaderLeadingBrandInfoTextsProducer::class)
@Dependency(BrandViewHeaderNewTagProducer::class, NewTag::class)
@Dependency(BrandViewHeaderResponseProducer::class)
@Dependency(BrandViewHeaderSamplesTagProducer::class, SamplesTag::class)
@Dependency(BrandViewHeaderSettingsProducer::class)
@Dependency(BrandViewHeaderShowroomTagProducer::class, ShowroomTag::class)
@Dependency(BrandViewHeaderTagsProducer::class)
@Dependency(BrandViewProximityInsightDecisionProducer::class)
@Dependency(CanMessageBrandProducer::class, CanMessageBrand::class)
@Dependency(DisplayedBrandMinimumProducer::class, DisplayedBrandMinimum::class)
@Dependency(EffectiveBrandMinimumProducer::class)
@Dependency(HasCurrentOrUpcomingMarketPromotionProducer::class, HasCurrentOrUpcomingMarketPromotion::class)
@Dependency(HasPreviousOrdersProducer::class, HasPreviousOrders::class)
@Dependency(InsiderApplicableMembershipBenefitsProducer::class)
@Dependency(IsApparelBrandProducer::class, IsApparelBrand::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(IsFollowingProducer::class, IsFollowing::class)
@Dependency(IsShowroomBrandProducer::class, IsShowroomBrand::class)
@Dependency(MarketListBannerProducer::class)
interface BrandViewHeaderComposite : Producer {
    @Produces
    fun produces(
        brandToken: Token<BRAND>,
        brand: Brand,
        retailer: Retailer?,
        retailerToken: Token<RETAILER>?,
        sessionData: SessionData,
        @CurrentUser currencyUnit: CurrencyUnit?,
        @ShouldShowDdpWhitelistedInfo shouldShowDdpWhitelistedInfo: Boolean,
        exclusivityInfo: BrandPageExclusivityInfo?,
        shippingDetails: ShippingDetails?,
        promoDisplayTexts: List<PromoDisplayText>,
    ): BrandViewHeaderResponse
}
