package com.faire.layout_compiler.producers

import com.faire.brand.reviews.ShouldComputeBrandRatings
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.LeanProductTileProducer.IncludeMarketBadge
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.brand_tiles.producers.IncludeProductPromoFallback
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.ProductsAlreadyEnhanced
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandTile
import com.faire.proto.data.QuickAddProductTile
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.ViewLayout
import java.time.Duration

@ProducerGraph
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
internal interface ViewLayoutProducerGraph : Producer {
    @Produces
    fun produce(
        context: LayoutCompilerContext,
        layoutCalculatorContext: LayoutCalculatorContext,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        @ShouldComputeBrandRatings shouldComputeBrandRatings: Boolean,
        @ProductsAlreadyEnhanced productsAlreadyEnhanced: Boolean = false, // should be always false for layout compiler
        @IncludeMarketBadge shouldIncludeMarketBadge: Boolean = true,
        // quickAddProductTiles should be always empty map as it is deprecated and will not be supported in layout service
        quickAddProductTiles: Map<String, QuickAddProductTile> = mapOf(),
        containerStyle: BrandTile.ContainerStyle = BrandTile.ContainerStyle.DEFAULT,
        @IncludeProductPromoFallback includeProductPromoFallback: Boolean = false,
    ): ViewLayout

    override val timeout: Duration?
        get() = Duration.ofSeconds(30)
}
