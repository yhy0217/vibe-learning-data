package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.FaireDirectIncentiveBadgeLabel
import com.faire.product_detail_page.producers.qualifiers.InsiderIncentiveBadgeLabel
import com.faire.product_detail_page.producers.qualifiers.ProductHeaderTagBadgeRetailer
import com.faire.product_detail_page.producers.qualifiers.ProductPromoMessages
import com.faire.proto.data.Brand
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Retailer
import com.faire.proto.layout.shared.HeaderTag
import jakarta.inject.Qualifier

/**
 * Assembles the PDP above-the-fold header tag badge row on its own, so `/product-promo-messages` can serve it
 * without running the whole [LayoutProductPageResponseProducerGraph].
 *
 * Kept in the same shape as `ProductHeaderTagBadgesProducerGraph` in backend-product-details-page so the two can
 * be diffed: same producers, same qualifiers, sorted the same way. The product, brand token and brand arrive as
 * graph inputs because the calling endpoint has already resolved them, and deriving them here would let the badge
 * row disagree with the promo messages it is parsed from.
 *
 * The retailer snapshot from that same endpoint transaction is a graph input too, under
 * [ProductHeaderTagBadgeRetailer]. Flattening [ExclusivityAgreementStateProducerGraph] also produces an
 * unqualified `Retailer?` via `RetailerProducer`. Those are the same token, not the same snapshot: promo and
 * Insider badges use the endpoint snapshot; exclusivity keeps the nested graph's later read because that graph
 * currently owns retailer resolution for endpoint 1.
 *
 * Where backend-product-details-page depends on `RetailerBrandsExclusivityInformationProducerGraph`, its
 * single-brand adapter `RetailerBrandExclusivityInformationFromMapProducer`, and the three producers that only
 * feed that graph's inputs (`BrandTokenToListProducer`, `SessionDataRetailerTokenProducer` and
 * `ShouldSkipExclusivityComputationsProducer`), this depends on [ExclusivityAgreementStateProducerGraph], which
 * owns all three internally. [ProductHeaderTagBadgesProducer] is the only consumer, and it needs only the state,
 * as on endpoint 1.
 */
@ProducerGraph
@TagProductArea(ProductArea.PRODUCT_PAGE)
@ProductHeaderTagBadgesExecutor
@Dependency(ExclusivityAgreementStateProducerGraph::class)
@Dependency(FaireDirectFirstOrderIncentiveProducer::class, FaireDirectIncentiveBadgeLabel::class)
@Dependency(InsiderDiscountIncentiveProducer::class, InsiderIncentiveBadgeLabel::class)
@Dependency(ProductHeaderTagBadgeSlotsProducer::class)
@Dependency(ProductHeaderTagBadgesProducer::class)
@Dependency(ProductPromoMessagesProducer::class, ProductPromoMessages::class)
@Dependency(SessionDataProducer::class)
internal interface ProductHeaderTagBadgesProducerGraph : Producer {
    @Produces
    fun produce(
        productToken: Token<PRODUCT>,
        product: LayoutProduct,
        brandToken: Token<BRAND>,
        brand: Brand,
        @ProductHeaderTagBadgeRetailer retailer: Retailer?,
    ): List<HeaderTag>
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class ProductHeaderTagBadgesExecutor
