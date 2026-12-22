package com.faire.layout.server_driven_ui_page_composers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.enrichment.products.RetrievalAndRankingDebugInfoAligner
import com.faire.enrichment.products.producers.BrowseContext
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LeanProductWithBrandTile
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutGridLayoutElementFromProducts @Inject constructor(
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
) : GridLayoutElementFromProducts {
    override fun getLayoutElement(
        retailerToken: Token<RETAILER>,
        categoryPageIdentifier: String,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        requestId: String,
        products: List<ProductForEnrichment>,
        renderingConfig: LegacyRenderingConfig,
        settingsToAssignOnGridView: Set<String>,
        filterKeys: List<String>,
    ): LayoutElement {
        val productTokens = products.map { it.token }
        val renderingConfigContext = RenderingConfigContext(
            productTokensByRenderingConfig = mapOf(renderingConfig to productTokens),
            browseContext = BrowseContext(
                pathIdentifier = categoryPageIdentifier,
                filterKeys = filterKeys,
                isBrandFirstCategory = false,
            ),
        )
        val result = layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = products,
            renderingConfig = renderingConfig,
            renderingConfigContext = renderingConfigContext,
            displayPage = ComponentDisplayPage.CATEGORY_PAGE,
        )

        val element = LayoutElement(
            retailerIdentifier = retailerToken.id,
            tokens = products.map { it.token.id },
            type = LayoutElement.Type.PRODUCT_TILE_GRID,
            onClickEventName = OnClickEventNames.CATEGORY_PAGE_FILTERABLE_PRODUCT_GRID_LIST,
            displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
            categoryPageIdentifier = categoryPageIdentifier,
            layoutElementDataAssignSettingsOnClientView = settingsToAssignOnGridView.toList(),
            loggingData = ComponentLoggingData(
                componentContainerDefinition = null, // will be set higher up the call stack
            ),
        )

        val debugIndexByKey = if (retrievalAndRankingDebugInfo == null) {
            mapOf()
        } else {
            RetrievalAndRankingDebugInfoAligner.indexByKey(
                products.mapNotNull { product ->
                    RetrievalAndRankingDebugInfoAligner.productKey(product.impressionId, product.token.id)
                },
            )
        }
        val layoutElementData = result.products[renderingConfig].orEmpty().map { productTile ->
            LayoutElementData(
                leanProductWithBrandTile = LeanProductWithBrandTile(
                    product = productTile.copy(
                        retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfoAligner.perProduct(
                            debugInfo = retrievalAndRankingDebugInfo,
                            indexByKey = debugIndexByKey,
                            impressionId = productTile.product?.impressionId,
                            productToken = productTile.product?.token,
                        ),
                    ),
                    brand = result.brands[productTile.product?.brandToken],
                ),
            )
        }

        return element.copy(
            layoutElementData = layoutElementData,
        )
    }
}
