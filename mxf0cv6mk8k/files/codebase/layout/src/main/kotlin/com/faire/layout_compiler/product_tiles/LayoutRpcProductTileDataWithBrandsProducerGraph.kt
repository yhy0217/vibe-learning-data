package com.faire.layout_compiler.product_tiles

import com.faire.brand.reviews.ShouldComputeBrandRatings
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ActionScopedCurrencyUnitProducer
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProducer
import com.faire.enrichment.brands.producers.BrandInsiderBenefitsProducer
import com.faire.enrichment.brands.producers.BrandMinimumOrderAmountProducer
import com.faire.enrichment.brands.producers.DisplayableBrandMinimumOrderAmountByBrandToken
import com.faire.enrichment.brands.producers.DisplayableBrandMinimumOrderAmountProducer
import com.faire.enrichment.brands.producers.InsiderLabelsProducer
import com.faire.enrichment.brands.producers.InsiderLabelsProducer.ForInsiderBenefitServiceRetailer
import com.faire.enrichment.brands.producers.TopShopBrandTokens
import com.faire.enrichment.brands.producers.TopShopBrandTokensProducer
import com.faire.enrichment.brands.producers.TopShopIconProducer
import com.faire.enrichment.products.producers.BasedInCityDisplayProducer
import com.faire.enrichment.products.producers.DedupFreeShipping
import com.faire.enrichment.products.producers.DedupeFreeShippingForTileProducer
import com.faire.enrichment.products.producers.FaireSourceLabelProducer
import com.faire.enrichment.products.producers.FreeShippingReasonsProducer
import com.faire.enrichment.products.producers.LeanProductTileBrandProducer
import com.faire.enrichment.products.producers.LeanProductTileProducer.IncludeMarketBadge
import com.faire.enrichment.products.producers.ProductTileInsiderLabelSurfaceProducer
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.enrichment.products.producers.ShipsFromDisplayProducer
import com.faire.enrichment.products.producers.UserSessionLocationProducer
import com.faire.enrichment.products.producers.VisibleFaireSourceLabelProducer
import com.faire.enrichment.products.producers.VisibleFaireSourceLabelsByBrandToken
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.LayoutEnrichmentExecutor
import com.faire.layout_compiler.product_tiles.adapters.BrandMinimumRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.EnrichmentBrandProducer
import com.faire.layout_compiler.product_tiles.adapters.LayoutProductTileDataWithBrandsProducer
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.ProductsAlreadyEnhanced
import com.faire.layout_compiler.product_tiles.producers.InsiderRetailerMilestoneProducer
import com.faire.layout_compiler.product_tiles.producers.VisibleProductTileDataProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.layout.LayoutBrand
import com.faire.scope.LegacyRenderingConfig

@ProducerGraph
@TagProductArea(ProductArea.PRODUCT_TILE)
@LayoutEnrichmentExecutor
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(BasedInCityDisplayProducer::class)
@Dependency(BrandInsiderBenefitsProducer::class)
@Dependency(BrandMinimumOrderAmountProducer::class)
@Dependency(BrandMinimumRetailerProducer::class)
@Dependency(DedupeFreeShippingForTileProducer::class, DedupFreeShipping::class)
@Dependency(DisplayableBrandMinimumOrderAmountProducer::class, DisplayableBrandMinimumOrderAmountByBrandToken::class)
@Dependency(EnrichmentBrandProducer::class)
@Dependency(FaireSourceLabelProducer::class)
@Dependency(FreeShippingReasonsProducer::class)
@Dependency(InsiderLabelsProducer::class)
@Dependency(InsiderRetailerMilestoneProducer::class, ForInsiderBenefitServiceRetailer::class)
@Dependency(LayoutProductTileDataWithBrandsProducer::class)
@Dependency(LayoutRpcCompositeProductTileDataProducer::class)
@Dependency(LeanProductTileBrandProducer::class)
@Dependency(ProductTileInsiderLabelSurfaceProducer::class)
@Dependency(SessionDataProducer::class)
@Dependency(ShipsFromDisplayProducer::class)
@Dependency(TopShopBrandTokensProducer::class, TopShopBrandTokens::class)
@Dependency(TopShopIconProducer::class)
@Dependency(UserSessionLocationProducer::class)
@Dependency(VisibleFaireSourceLabelProducer::class, VisibleFaireSourceLabelsByBrandToken::class)
@Dependency(VisibleProductTileDataProducer::class)
internal interface LayoutRpcProductTileDataWithBrandsProducerGraph : Producer {
    @Produces
    fun produce(
        @ProductsAlreadyEnhanced productsAlreadyEnhanced: Boolean = false,
        productTokens: List<Token<PRODUCT>>,
        productsByRenderingConfig: Map<LegacyRenderingConfig, List<Token<PRODUCT>>>,
        renderingConfigContext: RenderingConfigContext? = null,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo? = null,
        @ShouldComputeBrandRatings shouldComputeBrandRatings: Boolean = true,
        @IncludeMarketBadge shouldIncludeMarketBadge: Boolean = true,
        products: List<ProductForEnrichment>,
        // if providedLayoutEntities is provided, the graph will use them and ignore loading products or brands
        providedLayoutEntities: ProvidedLayoutEntities? = null,
        displayPage: ComponentDisplayPage,
    ): ProductTileDataWithBrands
}

data class ProvidedLayoutEntities(
    val products: List<LayoutProduct>,
    val brands: List<LayoutBrand>,
)
