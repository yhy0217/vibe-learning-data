package com.faire.carts.producers

import com.faire.brand.promos.producers.BrandCatalogPromoCollectionsProducer
import com.faire.brand.promos.producers.BrandPromoCollectionFilteringServiceRetailerProducer
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.producers.BrandCartsProducer.ShouldIncludeEmptyBrandCarts
import com.faire.carts.producers.qualifiers.BrandCartDetailsComparisonCompleted
import com.faire.carts.producers.qualifiers.BrandCartDetailsDiscrepancyCheck
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.ForCartsDataLoaders
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.localization.LocaleKey
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.promos.BrandPromoProductDataProducer

@TagProductArea(ProductArea.CART)
@ProducerGraph
@ForCartsDataLoaders
@Dependency(AugmentedCartItemsProducer::class)
@Dependency(BrandCartDetailGraphResultProducer::class)
@Dependency(BrandCartDetailsComparisonProducer::class, BrandCartDetailsComparisonCompleted::class)
@Dependency(BrandCartsProducer::class)
@Dependency(BrandCatalogPromoCollectionsProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandPromoCollectionFilteringServiceRetailerProducer::class)
@Dependency(BrandPromoProductDataProducer::class)
@Dependency(BrandTokensProducer::class)
@Dependency(CartBrandsProducer::class)
@Dependency(CartItemsWithoutProductFieldsProducer::class)
@Dependency(CartProductLeadTimeOverridesProducer::class)
@Dependency(CartProductOptionsProducer::class)
@Dependency(CartProductsProducer::class)
@Dependency(ComputedBrandCartDetailsProducer::class, ComputedBrandCartDetails::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(NoopAutoResolvedCartItemsWithoutProductFields::class)
@Dependency(PaginatedBrandCartsProducer::class)
@Dependency(PersistedBrandCartDetailsProducer::class, PersistedBrandCartDetails::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(RequestedShipDatesProducer::class, RequestedShipDates::class)
internal interface BrandCartDetailsGraph : Producer {
    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        filterArguments: FilterArguments,
        @CurrentUser localeKey: LocaleKey,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean = true,
        @BrandCartDetailsDiscrepancyCheck discrepancyCheckMode: BrandCartDetailsDiscrepancyCheckConfig,
    ): BrandCartDetailsGraphResult
}
