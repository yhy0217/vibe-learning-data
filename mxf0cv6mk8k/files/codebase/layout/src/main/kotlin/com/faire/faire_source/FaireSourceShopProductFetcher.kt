package com.faire.faire_source

import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.SessionDataProvider
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.SduiTileRenderableProductTileAdaptor
import com.faire.layout.server_driven_ui_page_composers.GridLayoutElementFromProducts
import com.faire.layout.withoutFaireSourceLabel
import com.faire.layout.withoutFindSimilarProductsMetadata
import com.faire.layout.withoutInsiderLabel
import com.faire.layout.withoutMinimumOrderAmount
import com.faire.layout_compiler.LayoutElementConverter
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsRequest
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductTileContainer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.ProductsCatNavClient.ProductsCatNavResponse
import com.faire.search.SearchFaireSourceShopProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Handles product-specific fetching and layout composition for the Faire Source Shop page.
 */
@Singleton
class FaireSourceShopProductFetcher @Inject internal constructor(
    private val gridLayoutElementFromProducts: GridLayoutElementFromProducts,
    private val impressionsRecorder: ImpressionsRecorder,
    private val layoutElementConverter: LayoutElementConverter,
    private val pageComposer: FaireSourceShopPageComposer,
    private val renderableProductTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getLayoutComponentsFromProducts(
        productCatNavResponse: ProductsCatNavResponse,
        requestId: String,
        retailerToken: Token<RETAILER>,
        productContainerDefinition: ProductContainerDefinition,
        filterKeys: List<String>,
        useExpandedTemplate: Boolean,
    ): LayoutComponents {
        val products = ProductForEnrichment.fromCatNav(productCatNavResponse)
        val enrichedGridLayoutElement = gridLayoutElementFromProducts.getLayoutElement(
            retailerToken = retailerToken,
            categoryPageIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            requestId = requestId,
            products = products,
            renderingConfig = LegacyRenderingConfig.DISCOVER,
            retrievalAndRankingDebugInfo = productCatNavResponse.retrievalAndRankingDebugInfo,
            settingsToAssignOnGridView = productCatNavResponse.settingsToAssignOnGridView,
        )
        return productLayoutComponents(
            enrichedGridLayoutElement = enrichedGridLayoutElement,
            requestId = requestId,
            productContainerDefinition = productContainerDefinition,
            pageNumber = productCatNavResponse.paginationData.pageNumber.toInt(),
            useExpandedTemplate = useExpandedTemplate,
            filterKeys = filterKeys,
            query = null,
        )
    }

    fun getProductLayoutComponentsFromShopSearch(
        searchResponse: SearchFaireSourceShopProductsClient.SearchFaireSourceShopProductResponse,
        requestId: String,
        retailerToken: Token<RETAILER>,
        productContainerDefinition: ProductContainerDefinition,
        query: String,
        filterKeys: List<String>,
        useExpandedTemplate: Boolean,
    ): LayoutComponents {
        val products = searchResponse.productTokens.map { token ->
            ProductForEnrichment(
                token = token,
                promotedBy = listOf(),
                isPromoted = null,
                impressionId = impressionsRecorder.generateImpressionId(),
            )
        }
        val enrichedGridLayoutElement = gridLayoutElementFromProducts.getLayoutElement(
            retailerToken = retailerToken,
            categoryPageIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            requestId = requestId,
            products = products,
            renderingConfig = LegacyRenderingConfig.DISCOVER,
            retrievalAndRankingDebugInfo = searchResponse.retrievalAndRankingDebugInfo,
            settingsToAssignOnGridView = searchResponse.settingsToAssignOnGridView,
        )
        return productLayoutComponents(
            enrichedGridLayoutElement = enrichedGridLayoutElement,
            requestId = requestId,
            productContainerDefinition = productContainerDefinition,
            pageNumber = searchResponse.paginationData.pageNumber
                .coerceIn(1L, Int.MAX_VALUE.toLong())
                .toInt(),
            useExpandedTemplate = useExpandedTemplate,
            query = query,
            filterKeys = filterKeys,
        )
    }

    fun recordProductTileImpressions(
        components: List<Component>,
        requestId: String,
        originalRequest: GetFaireSourceShopPageFilteredComponentsRequest,
        path: String,
    ) {
        val leanProductTiles = components.mapNotNull { component ->
            // Web uses productWithBrandInfoTile, while mobile clients use productTile
            component.tileWrapperComponent?.tile?.let { tile ->
                tile.productWithBrandInfoTile?.product ?: tile.productTile?.product
            }
        }
        val productContainerDefinition = components.firstOrNull()?.loggingData?.componentContainerDefinition?.productContainerDefinition

        // Always store the impression request, even if there are no products.
        // This ensures the requestId is recorded for attribution when frontend events are sent.
        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = originalRequest,
            path = path,
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = productContainerDefinition?.productSurfaceContainer,
                    productContainerVariant = productContainerDefinition?.productContainerVariant,
                ),
            ),
        )

        // Only record product tiles if there are products to record
        if (leanProductTiles.isNotEmpty()) {
            val brandsByToken = components.mapNotNull {
                it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.brand
            }.associate { brandInfo ->
                brandInfo.token!! to LeanProductTile.Brand(insiderBenefits = brandInfo.insiderBenefits)
            }

            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = impressionRequest,
                containerName = productContainerDefinition?.productSurfaceContainer?.name
                    ?: ProductTileContainer.FAIRE_SOURCE_SHOP_PRODUCT_LIST.name,
                tiles = leanProductTiles,
                brandsByToken = brandsByToken,
                productSurfaceContainer = productContainerDefinition?.productSurfaceContainer,
                productContainerVariant = productContainerDefinition?.productContainerVariant,
            )
        }
    }

    fun withRenderableProductTiles(
        layoutComponents: LayoutComponents,
        isMobileApp: Boolean,
    ): LayoutComponents {
        val hasProductTiles = layoutComponents.components.any { component ->
            val tile = component.tileWrapperComponent?.tile
            tile?.productTile != null || tile?.productWithBrandInfoTile != null
        }
        if (!hasProductTiles) return layoutComponents
        val sessionData = sessionDataProvider.get() ?: return layoutComponents
        val renderableTileAdaptor = renderableProductTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
        ) ?: return layoutComponents

        return layoutComponents.copy(
            components = layoutComponents.components.map { component ->
                val tileWrapperComponent = component.tileWrapperComponent
                val tile = tileWrapperComponent?.tile ?: return@map component
                component.copy(
                    tileWrapperComponent = tileWrapperComponent.copy(
                        tile = SduiTileRenderableProductTileAdaptor.adapt(
                            tile = tile,
                            renderableTileAdaptor = renderableTileAdaptor,
                            isMobileApp = isMobileApp,
                        ),
                    ),
                )
            },
        )
    }

    private fun productLayoutComponents(
        enrichedGridLayoutElement: LayoutElement,
        requestId: String,
        productContainerDefinition: ProductContainerDefinition,
        pageNumber: Int,
        useExpandedTemplate: Boolean,
        filterKeys: List<String>,
        query: String?,
    ): LayoutComponents {
        val gridComponent = layoutElementConverter.getFirstOrNullConvertedComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = enrichedGridLayoutElement)),
            requestId = requestId,
        )

        val tiles = gridComponent?.gridComponent?.tiles ?: listOf()
        val container = ComponentContainerDefinition(productContainerDefinition = productContainerDefinition)

        val transformedTiles = tiles.map { tile ->
            tile.withoutFindSimilarProductsMetadata()
                .withoutMinimumOrderAmount()
                .withoutFaireSourceLabel()
                .withoutInsiderLabel()
        }

        return pageComposer.buildLayoutComponentsFromTiles(
            tiles = transformedTiles,
            pageNumber = pageNumber,
            requestId = requestId,
            componentName = container.productContainerDefinition?.productSurfaceContainer?.name,
            componentContainerDefinition = container,
            query = query,
            filterKeys = filterKeys,
            useExpandedTemplate = useExpandedTemplate,
        )
    }
}
