package com.faire.layout.retailer_assistant

import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ActionScopedCurrencyUnitProducer
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProducer
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.enrichment.products.producers.ProductBrandPromoProducer
import com.faire.layout.retailer_assistant.RetailerAssistantActiveBrandsProducer.ActiveBrands
import com.faire.layout.retailer_assistant.RetailerAssistantActiveBrandsProducer.FetchedBrands
import com.faire.layout.retailer_assistant.RetailerAssistantAlcoholProductRestrictionsProducer.AlcoholRestrictedProducts
import com.faire.layout.retailer_assistant.RetailerAssistantBrandRestrictionsProducer.BrandRetailerRestrictions
import com.faire.layout.retailer_assistant.RetailerAssistantBrandTokensHidingPreordersProducer.BrandTokensHidingPreorders
import com.faire.layout.retailer_assistant.RetailerAssistantBrandTokensProducer.ProductBrandTokens
import com.faire.layout.retailer_assistant.RetailerAssistantCategoryPathsProducer.CategoryPathsByTaxonomyTypeToken
import com.faire.layout.retailer_assistant.RetailerAssistantOrderedBrandTokensProducer.OrderedBrandTokens
import com.faire.layout.retailer_assistant.RetailerAssistantPageProductsProducer.PageProducts
import com.faire.layout.retailer_assistant.RetailerAssistantProductRestrictionsProducer.ProductRetailerRestrictions
import com.faire.layout.retailer_assistant.RetailerAssistantVisiblePageProductsProducer.VisiblePageProducts
import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.layout_compiler.product_tiles.adapters.BrandProductPromoPriceCalculatorProductDataProducer
import com.faire.layout_compiler.product_tiles.adapters.InsiderBenefitServiceRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.InsiderBenefitsFetcherBrandsProducer
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.layout_compiler.product_tiles.producers.LayoutBrandProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutBrandTokenProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutRetailerProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutWireProductProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.LayoutRetailerToRetailerProducer
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.search_suggestions.producers.typeahead.BrandReviewsProducer

/**
 * Fetches the retailer assistant's product and brand records under a 3-class MECE visibility and
 * purchase-eligibility contract:
 * 1. Visible and purchasable: returned in `productsByToken` / `brandsByToken`.
 * 2. Visible, exclusivity-only (`BLOCKED`, `ZIPCODE_BLOCKED`): returned in `productsByToken` /
 *    `brandsByToken` with `brand.exclusivity.blockingState` populated.
 * 3. Invisible (`hiddenOrUnknownProductTokens` / `hiddenOrUnknownBrandTokens`): dropped server-side
 *    before brand enrichment or response assembly — covering inactive/internal brands, unpublished/
 *    delisted/0-option/hidden-preorder products, all non-dismissible brand restrictions (including
 *    `FaireEmployeeBrand` for non-employee retailers, dropping the brand and its products even when
 *    also exclusivity-blocked), and all non-dismissible product restrictions (without leaking
 *    unrequested parent brands into `brandsByToken` or `hiddenOrUnknownBrandTokens`).
 *
 * The product, brand, retailer, promo, Insider and review nodes are the product tile and product
 * page nodes; the Insider and free-shipping nodes are time-bounded and fail open.
 */
@ProducerGraph
@TagProductArea(ProductArea.AI_TOOLS)
@RetailerAssistantProducerExecutor
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProductDataProducer::class)
@Dependency(BrandReviewsProducer::class)
@Dependency(InsiderBenefitServiceRetailerProducer::class)
@Dependency(InsiderBenefitsFetcherBrandsProducer::class)
@Dependency(LayoutBrandProducer::class, FetchedBrands::class)
@Dependency(LayoutBrandTokenProducer::class, ProductBrandTokens::class)
@Dependency(LayoutRetailerProducer::class)
@Dependency(LayoutRetailerToRetailerProducer::class)
@Dependency(LayoutWireProductProducer::class, InitialProducts::class)
@Dependency(LocaleKeyProducer::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(RetailerAssistantActiveBrandsProducer::class, ActiveBrands::class)
@Dependency(RetailerAssistantAlcoholProductRestrictionsProducer::class, AlcoholRestrictedProducts::class)
@Dependency(RetailerAssistantBrandMinimumsProducer::class)
@Dependency(RetailerAssistantBrandPromoCollectionsProducer::class)
@Dependency(RetailerAssistantBrandRestrictionsProducer::class, BrandRetailerRestrictions::class)
@Dependency(RetailerAssistantBrandTokensHidingPreordersProducer::class, BrandTokensHidingPreorders::class)
@Dependency(RetailerAssistantBrandTokensProducer::class)
@Dependency(RetailerAssistantBrandsByTokenProducer::class)
@Dependency(RetailerAssistantBrandsProducer::class)
@Dependency(RetailerAssistantCandidateProductsProducer::class)
@Dependency(RetailerAssistantCategoryPathsProducer::class, CategoryPathsByTaxonomyTypeToken::class)
@Dependency(RetailerAssistantCategoryProductRestrictionsProducer::class)
@Dependency(RetailerAssistantDeliveryContextProducer::class)
@Dependency(RetailerAssistantExclusivityBlockedBrandsProducer::class)
@Dependency(RetailerAssistantFaireFundedPromosProducer::class)
@Dependency(RetailerAssistantFreeShippingOffersProducer::class)
@Dependency(RetailerAssistantFreeShippingRetailerContextProducer::class)
@Dependency(RetailerAssistantGeoProductRestrictionsProducer::class)
@Dependency(RetailerAssistantGuaranteedFreeShippingThresholdsProducer::class)
@Dependency(RetailerAssistantInsiderBenefitsProducer::class)
@Dependency(RetailerAssistantInsiderFreeShippingReasonsProducer::class)
@Dependency(RetailerAssistantLocalizedBrandDescriptionsProducer::class)
@Dependency(RetailerAssistantLocalizedProductDataProducer::class)
@Dependency(RetailerAssistantOptionInventoryProducer::class)
@Dependency(RetailerAssistantOptionPricingProducer::class)
@Dependency(RetailerAssistantOrderedBrandTokensProducer::class, OrderedBrandTokens::class)
@Dependency(RetailerAssistantPageProductsProducer::class, PageProducts::class)
@Dependency(RetailerAssistantPrepacksProducer::class)
@Dependency(RetailerAssistantProductBadgesProducer::class)
@Dependency(RetailerAssistantProductBiSignalsProducer::class)
@Dependency(RetailerAssistantProductRestrictionInputsProducer::class)
@Dependency(RetailerAssistantProductRestrictionsProducer::class, ProductRetailerRestrictions::class)
@Dependency(RetailerAssistantProductStateProducer::class)
@Dependency(RetailerAssistantProductTextProducer::class)
@Dependency(RetailerAssistantProductTokensProducer::class)
@Dependency(RetailerAssistantProductsProducer::class)
@Dependency(RetailerAssistantResponseProducer::class)
@Dependency(RetailerAssistantReturnedBrandsProducer::class)
@Dependency(RetailerAssistantShipToAddressProducer::class)
@Dependency(RetailerAssistantShipsFromAddressesProducer::class)
@Dependency(RetailerAssistantVisiblePageProductsProducer::class, VisiblePageProducts::class)
@Dependency(SessionDataProducer::class)
internal interface RetailerAssistantProductsAndBrandsProducerGraph : Producer {
    @Produces
    fun produce(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
        providedLayoutEntities: ProvidedLayoutEntities? = null,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse
}
