package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.BrandCartsProducer.ShouldIncludeEmptyBrandCarts
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.qualifiers.IsCartForBrandInvoice
import com.faire.carts.producers.qualifiers.IsCartForPurchaseOrder
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.v2.CartRetailer
import com.faire.core.session.CurrentUser
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.localization.LocaleKey
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.promos.BrandPromoProductDataProducer
import com.faire.proto.carts.BrandCart

@Dependency(AugmentedCartItemsProducer::class)
@Dependency(AutoResolveCartItemIssuesProducer::class)
@Dependency(BrandCartTokenByBrandTokenProducer::class)
@Dependency(BrandCartsProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandPromoProductDataProducer::class)
@Dependency(CartBrandsProducer::class)
@Dependency(CartItemIssuesProducer::class)
@Dependency(CartProductLeadTimeOverridesProducer::class)
@Dependency(CartProductOptionsProducer::class)
@Dependency(CartProductsProducer::class)
@Dependency(CompositeCartItemsWithoutProductFieldsProducer::class)
@Dependency(IsCartForBrandInvoiceProducer::class, IsCartForBrandInvoice::class)
@Dependency(IsCartForPurchaseOrderProducer::class, IsCartForPurchaseOrder::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(RequestedShipDatesProducer::class, RequestedShipDates::class)
internal interface CompositeBrandCartsProducer : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        paginatedBrandCartsData: PaginatedBrandCartsData,
        @CurrentUser localeKey: LocaleKey,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean,
    ): List<BrandCart>
}
