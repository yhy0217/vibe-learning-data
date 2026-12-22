package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.producers.FilterArgumentsProducer
import com.faire.carts.producers.BrandCartsProducer.ShouldIncludeEmptyBrandCarts
import com.faire.carts.producers.qualifiers.BrandsBlockedByExclusivity
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.producers.qualifiers.UserSessionCanPlaceOrder
import com.faire.carts.v2.CartRetailer
import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ActionScopedCurrencyUnitProducer
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces

@TagProductArea(ProductArea.CART)
@ProducerGraph
@CartFetcherExecutor
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(BrandCartCheckoutBlockedReasonProducer::class)
@Dependency(BrandCartReviewsProducer::class)
@Dependency(BrandExclusivityRestrictionsProducer::class, BrandsBlockedByExclusivity::class)
@Dependency(BrandRestrictionsProducer::class)
@Dependency(BrandStatsProducer::class)
@Dependency(CheckoutableBrandCartsComposite::class, CheckoutableBrandCarts::class)
@Dependency(CompositeBrandCartsProducer::class)
@Dependency(CompositeBrandMinimumsProducer::class)
@Dependency(FilterArgumentsProducer::class)
@Dependency(LocaleKeyProducer::class, CurrentUser::class)
@Dependency(PaginatedBrandCartsProducer::class)
@Dependency(ReadyToCheckoutBrandTokensProducer::class)
@Dependency(SessionCanPlaceOrderProducer::class, UserSessionCanPlaceOrder::class)
@Dependency(SessionDataProducer::class)
internal interface GetReadyToCheckoutBrandTokensProducerGraph : Producer {
    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean = false,
    ): ReadyToCheckoutBrandTokens
}
