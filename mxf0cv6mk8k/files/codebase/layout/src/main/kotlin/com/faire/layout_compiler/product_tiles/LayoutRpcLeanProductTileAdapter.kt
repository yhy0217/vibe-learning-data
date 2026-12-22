package com.faire.layout_compiler.product_tiles

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRpcLeanProductTileAdapter @Inject constructor(
    private val layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph,
    private val impressionsRecorder: ImpressionsRecorder,
) {
    /**
     * Convenience method to fetch LeanProductTiles from product tokens without needing to create RpcProducts.
     * Creates minimal ProductForEnrichment wrappers internally.
     *
     * Use this when you just need to display product info without tracking impressions or promotions.
     *
     * These tokens never came from a search/ranking candidate, so there is no search-issued impression id
     * to carry forward; a fresh one is generated here rather than left null.
     */
    fun toLeanProductTilesFromTokens(
        productTokens: List<Token<PRODUCT>>,
        renderingConfig: LegacyRenderingConfig,
        displayPage: ComponentDisplayPage,
        providedLayoutEntities: ProvidedLayoutEntities? = null,
    ): LeanProductTilesWithBrands {
        val products = productTokens.map { token ->
            ProductForEnrichment(
                token = token,
                promotedBy = listOf(),
                isPromoted = false,
                impressionId = impressionsRecorder.generateImpressionId(),
            )
        }
        return toLeanProductTiles(
            products = products,
            renderingConfig = renderingConfig,
            displayPage = displayPage,
            providedLayoutEntities = providedLayoutEntities,
        )
    }

    fun toLeanProductTiles(
        products: List<ProductForEnrichment>,
        renderingConfig: LegacyRenderingConfig,
        renderingConfigContext: RenderingConfigContext? = null,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo? = null,
        displayPage: ComponentDisplayPage,
        providedLayoutEntities: ProvidedLayoutEntities? = null,
    ): LeanProductTilesWithBrands {
        val productTokens = products.map { it.token }

        return layoutRpcProductTileDataWithBrandsProducerGraph.produce(
            productsAlreadyEnhanced = false,
            productTokens = productTokens,
            productsByRenderingConfig = mapOf(renderingConfig to productTokens),
            renderingConfigContext = renderingConfigContext,
            retrievalAndRankingDebugInfo = retrievalAndRankingDebugInfo,
            products = products,
            displayPage = displayPage,
            providedLayoutEntities = providedLayoutEntities,
        ).toLeanProductTilesWithBrands()
    }

    fun toLeanProductTiles(
        products: List<ProductForEnrichment>,
        productsByRenderingConfig: Map<LegacyRenderingConfig, List<Token<PRODUCT>>>,
        renderingConfigContext: RenderingConfigContext? = null,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo? = null,
        displayPage: ComponentDisplayPage,
        providedLayoutEntities: ProvidedLayoutEntities? = null,
    ): LeanProductTilesWithBrands {
        return layoutRpcProductTileDataWithBrandsProducerGraph.produce(
            productsAlreadyEnhanced = false,
            productTokens = products.map { it.token },
            productsByRenderingConfig = productsByRenderingConfig,
            renderingConfigContext = renderingConfigContext,
            retrievalAndRankingDebugInfo = retrievalAndRankingDebugInfo,
            products = products,
            displayPage = displayPage,
            providedLayoutEntities = providedLayoutEntities,
        ).toLeanProductTilesWithBrands()
    }
}
