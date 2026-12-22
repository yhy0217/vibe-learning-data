package com.faire.faire_source

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.RpcBrand
import com.faire.layout.actions.SduiRefinementResponseBuilder
import com.faire.layout.server_driven_ui_page_composers.BrandGridComponentFromBrands
import com.faire.layout.withoutFaireSourceLabel
import com.faire.layout.withoutInsiderLabel
import com.faire.layout.withoutMinimumOrderAmount
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandFiltersResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandRefinementsResponse
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.Tile
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.search.BrandsCatNavClient
import com.faire.search.BrandsCatNavClient.BrandsCatNavFilterSectionsResponse
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.searcher.SelectedKeyCounter
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Handles brand-specific fetching and layout composition for the Faire Source Shop page.
 */
@Singleton
class FaireSourceShopBrandFetcher @Inject internal constructor(
    private val brandGridComponentFromBrands: BrandGridComponentFromBrands,
    private val brandsCatNavClient: BrandsCatNavClient,
    private val impressionsRecorder: ImpressionsRecorder,
    private val navigationTreeService: NavigationTreeService,
    private val pageComposer: FaireSourceShopPageComposer,
) {
    fun getBrandViewFilteredComponents(
        originalRequest: GetFaireSourceShopPageBrandFilteredComponentsRequest,
        requestPath: String,
        retailerToken: Token<RETAILER>,
        paginationData: RequestPaginationData,
        useExpandedTemplate: Boolean,
        filterKeys: List<String>,
        isMobileApp: Boolean,
    ): GetFaireSourceShopPageBrandFilteredComponentsResponse {
        val catNavSearchResponse = brandsCatNavClient.search(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            retailerToken = retailerToken,
            paginationData = paginationData,
            filterKeys = filterKeys,
        )

        val requestId = catNavSearchResponse.requestId ?: ImpressionsRecorder.generateRequestId()
        val navigationTree = navigationTreeService.getTree(retailerToken = retailerToken)
        val brandGridComponent = brandGridComponentFromBrands.getBrandGridComponent(
            retailerToken = retailerToken,
            categoryPageIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            rpcBrands = RpcBrand.fromCatNav(catNavSearchResponse),
            requestId = requestId,
            navigationTree = navigationTree,
            productImagesByBrand = catNavSearchResponse.brandProductImages,
            filterKeys = filterKeys,
            displayPage = ComponentDisplayPage.CATEGORY_PAGE,
        )

        val layoutComponents = brandGridComponent?.let { component ->
            brandLayoutComponents(
                component = component,
                requestId = requestId,
                pageNumber = catNavSearchResponse.paginationData.pageNumber.toInt(),
                useExpandedTemplate = useExpandedTemplate,
                filterKeys = filterKeys,
            )
        } ?: pageComposer.buildEmptyResultsLayoutComponents(
            requestId = requestId,
            pageNumber = catNavSearchResponse.paginationData.pageNumber.toInt(),
            filterKeys = filterKeys,
            query = null,
        )

        recordBrandTileImpressions(
            components = layoutComponents.components,
            requestId = requestId,
            originalRequest = originalRequest,
            path = requestPath,
        )

        val totalCount = catNavSearchResponse.paginationData.totalResults

        val aboveFilterBarLayoutComponents = pageComposer.getAboveFilterBarLayoutComponents(
            isMobileApp = isMobileApp,
            requestId = requestId,
        )

        return GetFaireSourceShopPageBrandFilteredComponentsResponse(
            layoutComponents = layoutComponents,
            paginationData = catNavSearchResponse.paginationData.toPaginationData(),
            formattedTotalResultsCount = pageComposer.formatTotalResultsCount(totalCount),
            aboveFilterBarLayoutComponents = aboveFilterBarLayoutComponents,
        )
    }

    private fun brandLayoutComponents(
        component: Component,
        requestId: String,
        pageNumber: Int,
        useExpandedTemplate: Boolean,
        filterKeys: List<String>,
    ): LayoutComponents {
        val tiles = component.gridComponent?.tiles?.map { tile ->
            // Transform LARGE_BRAND_TILE to DEFAULT_BRAND_TILE for Faire Source
            // This is needed until support for LARGE_BRAND_TILE is rolled out on mobile
            tile.copy(
                brandTile = tile.brandTile?.copy(
                    variant = Tile.SduiBrandTileVariant.DEFAULT_BRAND_TILE,
                ),
            )
                .withoutMinimumOrderAmount()
                .withoutFaireSourceLabel()
                .withoutInsiderLabel()
        } ?: listOf()

        val brandContainerDefinition = BrandContainerDefinition(
            brandSurfaceContainer = BrandSurfaceContainer.FAIRE_SOURCE_SHOP_PAGE_ALL_BRANDS_GRID,
            brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
        )
        val componentContainerDefinition = ComponentContainerDefinition(
            brandContainerDefinition = brandContainerDefinition,
        )

        return pageComposer.buildLayoutComponentsFromTiles(
            tiles = tiles,
            pageNumber = pageNumber,
            requestId = requestId,
            componentName = BrandSurfaceContainer.FAIRE_SOURCE_SHOP_PAGE_ALL_BRANDS_GRID.name,
            componentContainerDefinition = componentContainerDefinition,
            filterKeys = filterKeys,
            query = null,
            useExpandedTemplate = useExpandedTemplate,
        )
    }

    private fun recordBrandTileImpressions(
        components: List<Component>,
        requestId: String,
        originalRequest: GetFaireSourceShopPageBrandFilteredComponentsRequest,
        path: String,
    ) {
        val brandTiles = components.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.brandTile?.brand
        }

        val brandContainerDefinition = components.firstOrNull()
            ?.loggingData
            ?.componentContainerDefinition
            ?.brandContainerDefinition

        // Always store the impression request, even if there are no brands.
        // This ensures the requestId is recorded for attribution when frontend events are sent.
        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = originalRequest,
            path = path,
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forBrand(
                    brandSurfaceContainer = brandContainerDefinition?.brandSurfaceContainer,
                    brandContainerVariant = brandContainerDefinition?.brandContainerVariant,
                ),
            ),
        )

        // Only record brand tiles if there are brands to record
        if (brandTiles.isEmpty()) return

        val containerName = brandContainerDefinition?.brandSurfaceContainer?.name
            ?: BrandSurfaceContainer.FAIRE_SOURCE_SHOP_PAGE_ALL_BRANDS_GRID.name

        impressionsRecorder.recordBrandTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = containerName,
            brandTiles = brandTiles,
            brandSurfaceContainer = brandContainerDefinition?.brandSurfaceContainer
                ?: BrandSurfaceContainer.FAIRE_SOURCE_SHOP_PAGE_ALL_BRANDS_GRID,
            brandContainerVariant = brandContainerDefinition?.brandContainerVariant,
        )
    }

    fun getBrandFilters(
        retailerToken: Token<RETAILER>,
        filterKeys: List<String>,
    ): GetFaireSourceShopPageBrandFiltersResponse {
        val filterSectionsResponse = getCatNavFilterSections(retailerToken = retailerToken, filterKeys = filterKeys)

        val totalBrandsCount = filterSectionsResponse.totalBrandsCount
        return GetFaireSourceShopPageBrandFiltersResponse(
            filterSections = filterSectionsResponse.filterSections,
            totalResultsCount = totalBrandsCount,
            formattedTotalResultsCount = pageComposer.formatTotalResultsCount(totalBrandsCount),
        )
    }

    fun getBrandRefinements(
        retailerToken: Token<RETAILER>,
        filterKeys: List<String>,
    ): GetFaireSourceShopPageBrandRefinementsResponse {
        val filterSectionsResponse = getCatNavFilterSections(retailerToken = retailerToken, filterKeys = filterKeys)
        val refinementContainer = filterSectionsResponse.refinementContainer ?: RefinementContainer()
        val menuAndBar = SduiRefinementResponseBuilder.build(refinementContainer)

        val totalBrandsCount = filterSectionsResponse.totalBrandsCount
        return GetFaireSourceShopPageBrandRefinementsResponse(
            menu = menuAndBar.menu,
            bar = menuAndBar.bar,
            totalResultsCount = totalBrandsCount,
            formattedTotalResultsCount = pageComposer.formatTotalResultsCount(totalBrandsCount),
            selectedKeyCount = SelectedKeyCounter.countSelectedKeys(
                refinementContainer.refinementSections,
                refinementContainer.refinementPills,
            ),
        )
    }

    private fun getCatNavFilterSections(
        retailerToken: Token<RETAILER>,
        filterKeys: List<String>,
    ): BrandsCatNavFilterSectionsResponse = brandsCatNavClient.getBrandsCatNavFilterSections(
        categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
        retailerToken = retailerToken,
        filterKeys = filterKeys,
    )
}
