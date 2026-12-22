package com.faire.brand_page

import com.faire.brand.banner.BrandViewBannerUniversalTermsProducer
import com.faire.brand.banner.BrandViewBannerVolumePricingProducer
import com.faire.brand.banner.produer_qualifiers.UniversalTermsPromo
import com.faire.brand.banner.produer_qualifiers.VolumePricing
import com.faire.brand.header.BrandViewHeaderComposite
import com.faire.brand.header.BrandViewHeaderPromoCardsComposite
import com.faire.brand.header.BrandViewHeaderShippingDetailsProducer
import com.faire.brand.header.BrandViewHeaderWithPromoCardsProducerGraphExecutor
import com.faire.brand.header.ShouldShowDdpWhitelistedInfoProducer
import com.faire.brand.header.producer_qualifiers.ShouldShowDdpWhitelistedInfo
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.NullableActionScopedCurrencyUnitProducer
import com.faire.core.session.SessionDataProducer
import com.faire.core.session.SessionDataRetailerTokenProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.RetailerProducer

/**
 * The `/header` graph with the promo cards in the header. It lists the same producers as
 * [LayoutBrandPageHeaderProducerGraph], with [BrandViewHeaderPromoCardsComposite] and the `@VolumePricing`
 * [BrandViewBannerVolumePricingProducer] in place of `EmptyPromoDisplayTextsProducer`.
 */
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@ProducerGraph
@BrandViewHeaderWithPromoCardsProducerGraphExecutor
@Dependency(BrandViewBannerUniversalTermsProducer::class, UniversalTermsPromo::class)
@Dependency(BrandViewBannerVolumePricingProducer::class, VolumePricing::class)
@Dependency(BrandViewHeaderComposite::class)
@Dependency(BrandViewHeaderPromoCardsComposite::class)
@Dependency(BrandViewHeaderShippingDetailsProducer::class)
@Dependency(LayoutBrandPageBrandProducer::class)
@Dependency(LayoutBrandPageExclusivityInfoProducer::class)
@Dependency(LayoutBrandPageRetailerProducer::class)
@Dependency(NullableActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(RetailerProducer::class)
@Dependency(SessionDataProducer::class)
@Dependency(SessionDataRetailerTokenProducer::class)
@Dependency(ShouldShowDdpWhitelistedInfoProducer::class, ShouldShowDdpWhitelistedInfo::class)
internal interface LayoutBrandPageHeaderWithPromoCardsProducerGraph : Producer {
    @Produces
    fun getHeader(brandToken: Token<BRAND>): BrandViewHeaderResponse
}
