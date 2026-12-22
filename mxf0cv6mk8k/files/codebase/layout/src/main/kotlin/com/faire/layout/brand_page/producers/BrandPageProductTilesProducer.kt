package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.enrichment.products.producers.EvaluateContext
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.BrandPageInStockLeadTimeTextResolver
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.SearchBrandProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageProductTilesProducer @Inject constructor(
    private val tileService: TileService,
    private val productTileContainerStyleApplier: ProductTileContainerStyleApplier,
    private val brandPageInStockLeadTimeTextResolver: BrandPageInStockLeadTimeTextResolver,
) : Producer {
    @Produces
    fun produces(
        searchResponse: SearchBrandProductsClient.SearchBrandProductResponse,
        brandToken: Token<BRAND>,
        @FilterKeys filterKeys: List<String>,
    ): ProductTileServiceResults {
        val productTokenIds = searchResponse.productTokens.map { it.id }
        val tileResults = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = productTokenIds,
            displayPage = ComponentDisplayPage.BRAND_PAGE,
            renderingConfig = BrandPageGridRenderingConfigResolver.resolveRenderingConfig(filterKeys),
            renderingConfigContext = RenderingConfigContext(
                evaluateContext = EvaluateContext(brandTokens = setOf(brandToken)),
                inStockLeadTimeTextProvider = brandPageInStockLeadTimeTextResolver.resolve(filterKeys, brandToken),
            ),
            // Null unless the request asked for debug info, which only employees can do. Without
            // this the grid surfaces the retrieval queries but no per-tile ranking overlay, since
            // the rest of the brand page layout only forwards retrievalDebugInfo.queries.
            retrievalAndRankingDebugInfo = searchResponse.retrievalAndRankingDebugInfo,
        )
        return tileResults.copy(
            productTiles = productTileContainerStyleApplier.applyForGridSurface(tileResults.productTiles),
        )
    }
}
