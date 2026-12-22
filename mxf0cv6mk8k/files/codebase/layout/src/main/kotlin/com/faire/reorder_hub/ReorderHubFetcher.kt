package com.faire.reorder_hub

import com.faire.api.requireRequestNotNull
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.generateLayoutID
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetReorderHubSDUIFiltersRequest
import com.faire.proto.data.GetReorderHubSDUIFiltersResponse
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLoggingData
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.reorder_hub.producers.ReorderHubLayoutProducerGraph
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchProductsClient
import com.faire.search.filters.SearchFilterKeys.SORTING_KEY_PREFIX
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FILTER_BAR_COMPONENT_CLASS_NAME = "FilterBarComponent"
private val logger = Logger.getLogger(ProductArea.REORDER_HUB)

@Singleton
internal class ReorderHubFetcher @Inject constructor(
    private val reorderHubLayoutProducerGraph: ReorderHubLayoutProducerGraph,
    private val impressionsRecorder: ImpressionsRecorder,
    private val searchClient: SearchProductsClient,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getViewLayout(): ViewLayout {
        val requestId = ImpressionsRecorder.generateRequestId()

        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        val contentWidth = if (!isMobileApp) ContentWidth.DESKTOP_XLARGE else null

        val filterablePaginatedSection = Section(
            id = generateLayoutID(),
            loggingData = SectionLoggingData(
                sectionType = FilterablePaginatedSection::class.java.simpleName,
                sectionPosition = 1,
            ),
            isRequiredForInteractivity = true,
            style = SectionStyle(
                contentWidth = contentWidth,
                responsiveHorizontalPadding = ProductListingGridStyleResolver.screenEdgePadding(
                    isGridImmersionEnabled = isMobileApp && isGridImmersionEnabled(),
                    tabletPageGutter = Spacing.R,
                    desktopPageGutter = if (isMobileApp) Spacing.R else Spacing.XXL,
                ),
            ),
            filterablePaginatedSection = FilterablePaginatedSection(
                interPageSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.XS),
                filterBarConfiguration = FilterablePaginatedSection.FilterBarConfiguration(
                    loggingData = ComponentLoggingData(
                        componentType = FILTER_BAR_COMPONENT_CLASS_NAME,
                        requestId = requestId,
                        componentName = "FILTER_BAR_COMPONENT",
                        componentContainerDefinition = null, // Component doesn't hold product or brand tiles
                    ),
                ),
            ),
        )

        return ViewLayout(
            id = generateLayoutID(),
            loggingData = ViewLoggingData(
                viewDisplayPage = DisplayPageType.REORDER_HUB,
                requestId = requestId,
                containerIdentifier = "reorder_hub",
            ),
            content = listOf(filterablePaginatedSection),
        )
    }

    fun getFilteredComponents(
        impressionPath: String,
        request: GetReorderHubPageSDUIFilteredComponentsRequest,
    ): GetReorderHubPageSDUIFilteredComponentsResponse {
        val paginationData = requireRequestNotNull(request.paginationData) { "paginationData is required" }

        val requestId = ImpressionsRecorder.generateRequestId()
        val layoutData = reorderHubLayoutProducerGraph.produce(
            requestId = requestId,
            query = request.pageIdentifier?.searchQuery?.query,
            filterKeys = request.filterKeys,
            paginationData = paginationData,
            returnRetrievalAndRankingDebugInfo = request.returnDebugInfo == true,
        )

        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = request,
            path = impressionPath,
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
        )

        val tiles = layoutData.leanProductTilesWithBrands.products[LegacyRenderingConfig.DISCOVER_PREVIOUS_ORDERED_FOCUS].orEmpty()
        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            tiles = tiles,
            brandsByToken = layoutData.leanProductTilesWithBrands.brands,
            containerName = ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID.name,
            productSurfaceContainer = ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            postSlottingCandidateSetIdByImpressionId = layoutData.postSlottingCandidateSetId?.let { candidateSetId ->
                tiles.mapNotNull { it.product?.impressionId }.associateWith { candidateSetId }
            }.orEmpty(),
        )

        return layoutData.response
    }

    private fun isGridImmersionEnabled(): Boolean =
        RetailerSessionData.fromSessionData(sessionDataProvider.get())?.let { retailerSessionData ->
            settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        } ?: false

    fun getFilters(request: GetReorderHubSDUIFiltersRequest): GetReorderHubSDUIFiltersResponse {
        val requestId = ImpressionsRecorder.generateRequestId()
        val response = searchClient.fetchReorderHubFilters(
            requestId = requestId,
            query = request.pageIdentifier?.searchQuery?.query,
            filterKeys = request.filterKeys,
        )

        if (response.totalProductsCount == null) {
            logger.error(
                message = "Failed to fetch reorder hub filters",
                metadata = mapOf(
                    "faire.filterSections" to response.filterSections.map { it.fieldName },
                    "faire.totalProductsCount" to "null",
                    "faire.formattedTotalProductsCount" to (response.formattedTotalProductsCount ?: "null"),
                ),
            )
        }

        val nonSortFilterSelected = request.filterKeys.asSequence().none { !it.startsWith(SORTING_KEY_PREFIX) }
        return GetReorderHubSDUIFiltersResponse(
            filterSections = if (response.totalProductsCount == 0L && nonSortFilterSelected) listOf() else response.filterSections,
            totalResultsCount = response.totalProductsCount,
            formattedTotalResultsCount = response.formattedTotalProductsCount,
        )
    }
}
