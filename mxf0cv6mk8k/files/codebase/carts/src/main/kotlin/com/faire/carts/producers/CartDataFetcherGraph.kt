package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.producers.BrandCartsProducer.ShouldIncludeEmptyBrandCarts
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.producers.qualifiers.SkipItemsMissingProductData
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.ForCartsDataLoaders
import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.promos.BrandPromoProductDataProducer

@TagProductArea(ProductArea.CART)
@ProducerGraph
@ForCartsDataLoaders
@Dependency(AugmentedCartItemsProducer::class)
@Dependency(BrandCartsProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandPromoProductDataProducer::class)
@Dependency(CartBrandsProducer::class)
@Dependency(CartDataWithCartProductProducer::class)
@Dependency(CartItemsWithoutProductFieldsProducer::class)
@Dependency(CartProductLeadTimeOverridesProducer::class)
@Dependency(CartProductOptionsProducer::class)
@Dependency(CartProductsProducer::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(ItemsWithProductDataProducer::class)
@Dependency(LocaleKeyProducer::class, CurrentUser::class)
@Dependency(PaginatedBrandCartsProducer::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(ProductDataPartitionProducer::class)
@Dependency(RequestedShipDatesProducer::class, RequestedShipDates::class)
internal interface CartDataFetcherGraph : Producer {
    @Produces
    fun produce(
        retailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        filterArguments: FilterArguments,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean = false,
        @SkipItemsMissingProductData skipItemsMissingProductData: Boolean = false,
    ): CartDataWithCartProduct
}
