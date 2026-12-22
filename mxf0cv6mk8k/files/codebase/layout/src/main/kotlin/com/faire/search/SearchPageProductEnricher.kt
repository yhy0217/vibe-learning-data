package com.faire.search

import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.producers.DiscoverSearchContext
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.LayoutSearchSuggestionSettings
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchPageProductEnricher @Inject constructor(
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val containerStyleApplier: ProductTileContainerStyleApplier,
    private val settings: Settings,
) {
    fun enrichProducts(
        tileData: SearchPageTileData,
        displayPage: ComponentDisplayPage,
    ): SearchPageTileData.EnrichedDataByContainer {
        val context = tileData.searchPageTileEnrichmentContext
        val allProducts = tileData.getAllProducts()

        val layoutLeanProductTilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = allProducts,
            productsByRenderingConfig = tileData.getProductsByRenderingConfig(),
            renderingConfigContext = discoverSearchRenderingConfigContext(tileData),
            retrievalAndRankingDebugInfo = context.retrievalAndRankingDebugInfo,
            displayPage = displayPage,
        )

        val enrichedDataByContainer = tileData.getEnrichedDataByContainer(layoutLeanProductTilesWithBrands)

        return tileData.applyTileCustomizations(
            containerStyleApplier = containerStyleApplier,
            enrichedData = enrichedDataByContainer,
        )
    }

    private fun discoverSearchRenderingConfigContext(tileData: SearchPageTileData): RenderingConfigContext? {
        val retailerSessionData = RetailerSessionData.fromSessionData(
            tileData.searchPageTileEnrichmentContext.sessionData,
        ) ?: return null
        val cacheKey = tileData.getVerticalTilesCacheKey(retailerSessionData.retailerToken.id)
        val thresholdProducts = tileData.getVerticalTilesThresholdProducts()
        val thresholdProductTokensByImpressionId = if (cacheKey != null) {
            thresholdProducts.productTokensByImpressionId
        } else {
            mapOf()
        }
        return RenderingConfigContext(
            discoverSearchContext = DiscoverSearchContext(
                cacheKey = cacheKey.orEmpty(),
                pageNumber = tileData.searchPageTileEnrichmentContext.pageNumber,
                thresholdProductTokensByImpressionId = thresholdProductTokensByImpressionId,
                container = thresholdProducts.container,
                thresholdPercentage = settings.get(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE),
                predeterminedShowVerticalTiles = tileData.searchPageTileEnrichmentContext.predeterminedShowVerticalTiles,
                containerByImpressionId = tileData.getContainerByImpressionId(),
            ),
        )
    }
}
