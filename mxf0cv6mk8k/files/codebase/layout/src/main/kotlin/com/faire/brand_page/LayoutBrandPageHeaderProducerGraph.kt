package com.faire.brand_page

import com.faire.brand.header.BrandViewHeaderComposite
import com.faire.brand.header.BrandViewHeaderProducerGraphExecutor
import com.faire.brand.header.BrandViewHeaderShippingDetailsProducer
import com.faire.brand.header.EmptyPromoDisplayTextsProducer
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
 * The `/header` graph without the promo cards in the header, over the shared [BrandViewHeaderComposite]. The brand,
 * `Retailer?` and exclusivity info come from Layout producers; the shipping details and the DDP-whitelisted flag come
 * from the shared producers over Layout's `BrandPageShippingDetailsFactory`. [LayoutBrandPageRetailerProducer]
 * supplies `Retailer?` with the order-minimum overrides, so `LayoutRetailerToRetailerProducer`, which also produces
 * `Retailer?`, must not be listed as well.
 */
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@ProducerGraph
@BrandViewHeaderProducerGraphExecutor
@Dependency(BrandViewHeaderComposite::class)
@Dependency(BrandViewHeaderShippingDetailsProducer::class)
@Dependency(EmptyPromoDisplayTextsProducer::class)
@Dependency(LayoutBrandPageBrandProducer::class)
@Dependency(LayoutBrandPageExclusivityInfoProducer::class)
@Dependency(LayoutBrandPageRetailerProducer::class)
@Dependency(NullableActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(RetailerProducer::class)
@Dependency(SessionDataProducer::class)
@Dependency(SessionDataRetailerTokenProducer::class)
@Dependency(ShouldShowDdpWhitelistedInfoProducer::class, ShouldShowDdpWhitelistedInfo::class)
internal interface LayoutBrandPageHeaderProducerGraph : Producer {
    @Produces
    fun getHeader(brandToken: Token<BRAND>): BrandViewHeaderResponse
}
