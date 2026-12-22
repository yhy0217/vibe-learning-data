package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.events.ImpressionsRecorder
import com.faire.faire_source.FaireSourceShopPageComposer
import com.faire.faire_source.FaireSourceShopProductFetcher
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_SHOP_PAGE_SIZE
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.Pagination
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterSection
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageFiltersRequest
import com.faire.proto.data.GetFaireSourceShopPageFiltersResponse
import com.faire.proto.data.GetFaireSourceShopPageRefinementsRequest
import com.faire.proto.data.GetFaireSourceShopPageRefinementsResponse
import com.faire.proto.data.GetFaireSourceShopPageViewLayoutResponse
import com.faire.proto.data.PaginationData
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import com.faire.proto.data.SearchProductsCatNavFilterSectionsResponse
import com.faire.proto.data.UserRole
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.FaireSourceHubCatNavClient
import com.faire.search.ProductsCatNavClient
import com.faire.search.SearchFaireSourceShopProductsClient
import com.faire.search.SearchProductsClient
import com.faire.search.SearchQueryProcessingClient
import com.faire.search.client.utils.SearchSource
import com.faire.search.filters.SearchFilterKeys.FAIRE_SOURCE_FILTER_KEY
import com.faire.search.filters.SupportedCatNavFilterKey
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.faire.search.searcher.SelectedKeyCounter
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import com.faire.search.client.utils.RequestPaginationData as SearchRequestPaginationData

/**
 * Product-view endpoints for the Faire Source shop page.
 *
 * The shop can render either product tiles or brand tiles.
 * We keep separate actions because the brand view has different search/filtering logic
 * and we want layout components to remain free to diverge.
 */
@Singleton
@OpenForTesting
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceShopProductViewAction @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val catNavClient: ProductsCatNavClient,
    private val faireSourceHubCatNavClient: FaireSourceHubCatNavClient,
    private val pageComposer: FaireSourceShopPageComposer,
    private val productFetcher: FaireSourceShopProductFetcher,
    private val searchFaireSourceShopProductsClient: SearchFaireSourceShopProductsClient,
    private val searchProductsClient: SearchProductsClient,
    private val searchQueryProcessingClient: SearchQueryProcessingClient,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val supportedCatNavFilterKeyFactory: SupportedCatNavFilterKeyFactory,
) : WebAction {

    @Get("/api/v3/layout/faire-source-shop/view-layout")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    fun getFaireSourceShopViewLayout(
        // Cliennts may decide to show search results on the same page or on a separate page. This allows them to tell us which they do.
        @QueryParam("displayPageType") displayPageType: DisplayPageType?,
    ): GetFaireSourceShopPageViewLayoutResponse {
        val viewLayout = pageComposer.getViewLayout(
            sessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()),
            displayPageType = displayPageType,
        )
        return GetFaireSourceShopPageViewLayoutResponse(viewLayout = viewLayout)
    }

    @Post("/api/v3/layout/faire-source-shop/filtered-components")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DoNotLogRequest
    fun getFaireSourceShopFilteredComponents(
        @RequestBody request: GetFaireSourceShopPageFilteredComponentsRequest,
    ): GetFaireSourceShopPageFilteredComponentsResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: return GetFaireSourceShopPageFilteredComponentsResponse()
        val isMobileApp = actionScopedRequestInformation.getOrThrow().isMobileApp

        val query = request.query?.takeIf { it.isNotBlank() }
        val pagination = resolveFaireSourceShopPagination(request.paginationData)
        val requestWithResolvedPagination = request.copy(
            paginationData = RequestPaginationData(
                pageNumber = pagination.pageNumber,
                pageSize = pagination.pageSize,
            ),
        )

        return if (query != null) {
            getFaireSourceShopFilteredComponentsForQuery(
                query = query,
                filterKeys = request.filterKeys,
                pagination = pagination,
                retailerToken = retailerToken,
                isMobileApp = isMobileApp,
                request = requestWithResolvedPagination,
            )
        } else {
            getFaireSourceShopFilteredComponentsForCategory(
                filterKeys = request.filterKeys,
                pagination = pagination,
                returnDebugInfo = request.returnDebugInfo ?: false,
                retailerToken = retailerToken,
                isMobileApp = isMobileApp,
                request = requestWithResolvedPagination,
            )
        }
    }

    private fun getFaireSourceShopFilteredComponentsForCategory(
        filterKeys: List<String>,
        pagination: Pagination,
        returnDebugInfo: Boolean,
        retailerToken: Token<RETAILER>,
        isMobileApp: Boolean,
        request: GetFaireSourceShopPageFilteredComponentsRequest,
    ): GetFaireSourceShopPageFilteredComponentsResponse {
        val searchPaginationData = SearchRequestPaginationData(
            pageNumber = pagination.pageNumber,
            pageSize = pagination.pageSize,
        )

        val productContainerDefinition = getProductContainerDefinition(request)
        val catNavSearchResponse = faireSourceHubCatNavClient.search(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            retailerToken = retailerToken,
            paginationData = searchPaginationData,
            filterKeys = getCatNavFilterKeys(filterKeys),
            returnRetrievalAndRankingDebugInfo = returnDebugInfo,
            productContainerDefinition = productContainerDefinition,
        )

        val requestId = catNavSearchResponse.requestId ?: ImpressionsRecorder.generateRequestId()
        val layoutComponents = productFetcher.getLayoutComponentsFromProducts(
            productCatNavResponse = catNavSearchResponse,
            requestId = requestId,
            retailerToken = retailerToken,
            productContainerDefinition = productContainerDefinition,
            filterKeys = filterKeys,
            useExpandedTemplate = pagination.useExpandedTemplate,
        )

        productFetcher.recordProductTileImpressions(
            components = layoutComponents.components,
            requestId = requestId,
            originalRequest = request,
            path = "/api/v3/layout/faire-source-shop/filtered-components",
        )

        val aboveFilterBarLayoutComponents = pageComposer.getAboveFilterBarLayoutComponents(
            isMobileApp = isMobileApp,
            requestId = requestId,
        )

        val totalCount = catNavSearchResponse.paginationData.totalResults

        return GetFaireSourceShopPageFilteredComponentsResponse(
            layoutComponents = productFetcher.withRenderableProductTiles(layoutComponents, isMobileApp),
            paginationData = catNavSearchResponse.paginationData.toPaginationData(),
            aboveFilterBarLayoutComponents = aboveFilterBarLayoutComponents,
            formattedTotalResultsCount = pageComposer.formatTotalResultsCount(totalCount),
        )
    }

    private fun getFaireSourceShopFilteredComponentsForQuery(
        query: String,
        filterKeys: List<String>,
        pagination: Pagination,
        retailerToken: Token<RETAILER>,
        isMobileApp: Boolean,
        request: GetFaireSourceShopPageFilteredComponentsRequest,
    ): GetFaireSourceShopPageFilteredComponentsResponse {
        val pageSize = pagination.pageSize
        val pageNumber = pagination.pageNumber
        val requestId = ImpressionsRecorder.generateRequestId()

        val processQueryTextResponse = searchQueryProcessingClient.processQueryText(
            query = query,
            requestId = requestId,
            doQuerySpellCheck = null,
            referrerType = null,
            inputType = null,
        )

        val productContainerDefinition = getProductContainerDefinition(request)

        // FBF catalog scope is applied by SearchFaireSourceShopProducts; do not force faire_source:true.
        val bpsFilterKeys = (processQueryTextResponse.inferredFilterKeys + filterKeys).distinct()
        val searchResponse = searchFaireSourceShopProductsClient.searchFaireSourceShopProducts(
            retailerToken = retailerToken,
            paginationData = SearchRequestPaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
            ),
            query = processQueryTextResponse.rawQueryText ?: query,
            requestId = requestId,
            filterKeys = bpsFilterKeys,
            returnRetrievalAndRankingDebugInfo = request.returnDebugInfo == true,
            productContainerDefinition = productContainerDefinition,
        )
        val layoutComponents = productFetcher.getProductLayoutComponentsFromShopSearch(
            searchResponse = searchResponse,
            requestId = requestId,
            retailerToken = retailerToken,
            productContainerDefinition = productContainerDefinition,
            query = query,
            filterKeys = filterKeys,
            useExpandedTemplate = pagination.useExpandedTemplate,
        )
        val responsePaginationData = PaginationData(
            totalResults = searchResponse.paginationData.totalResults,
            pageSize = pageSize,
            pageNumber = pageNumber,
            pageCount = searchResponse.paginationData.pageCount,
        )

        if (layoutComponents.components.isNotEmpty()) {
            productFetcher.recordProductTileImpressions(
                components = layoutComponents.components,
                requestId = requestId,
                originalRequest = request,
                path = "/api/v3/layout/faire-source-shop/filtered-components",
            )
        }

        val aboveFilterBarLayoutComponents = pageComposer.getAboveFilterBarLayoutComponents(
            isMobileApp = isMobileApp,
            requestId = requestId,
        )

        val totalCount = responsePaginationData.totalResults

        return GetFaireSourceShopPageFilteredComponentsResponse(
            layoutComponents = productFetcher.withRenderableProductTiles(layoutComponents, isMobileApp),
            paginationData = responsePaginationData,
            aboveFilterBarLayoutComponents = aboveFilterBarLayoutComponents,
            formattedTotalResultsCount = pageComposer.formatTotalResultsCount(totalCount),
        )
    }

    @Post("/api/v3/layout/faire-source-shop/filters")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DoNotLogRequest
    fun getFaireSourceShopFilters(
        @RequestBody request: GetFaireSourceShopPageFiltersRequest,
    ): GetFaireSourceShopPageFiltersResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: return GetFaireSourceShopPageFiltersResponse()

        val filterData = fetchFilterData(
            query = request.query,
            filterKeys = request.filterKeys,
            retailerToken = retailerToken,
        )
        return GetFaireSourceShopPageFiltersResponse(
            filterSections = filterData.filterSections,
            totalResultsCount = filterData.totalCount,
            formattedTotalResultsCount = pageComposer.formatTotalResultsCount(filterData.totalCount),
        )
    }

    @Post("/api/v3/layout/faire-source-shop/refinements")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DoNotLogRequest
    @EnableInputValidation
    fun getFaireSourceShopRefinements(
        @RequestBody request: GetFaireSourceShopPageRefinementsRequest,
    ): GetFaireSourceShopPageRefinementsResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken
            ?: throw unauthorized("No retailer token found")

        val filterData = fetchFilterData(
            query = request.query,
            filterKeys = request.filterKeys,
            retailerToken = retailerToken,
        )
        val container = filterData.refinementContainer ?: RefinementContainer()
        val menuAndBar = SduiRefinementResponseBuilder.build(container)
        return GetFaireSourceShopPageRefinementsResponse(
            menu = menuAndBar.menu,
            bar = menuAndBar.bar,
            totalProductsCount = filterData.totalCount,
            formattedTotalProductsCount = pageComposer.formatTotalResultsCount(filterData.totalCount),
            selectedKeyCount = SelectedKeyCounter.countSelectedKeys(
                container.refinementSections,
                container.refinementPills,
            ),
        )
    }

    private data class FilterData(
        val totalCount: Long?,
        val filterSections: List<FilterSection>,
        val refinementContainer: RefinementContainer?,
    )

    private fun fetchFilterData(
        query: String?,
        filterKeys: List<String>,
        retailerToken: Token<RETAILER>,
    ): FilterData {
        val nonBlankQuery = query?.takeIf { it.isNotBlank() }
        if (nonBlankQuery != null) {
            val response = fetchFilterSectionsForQuery(
                query = nonBlankQuery,
                filterKeys = filterKeys,
                retailerToken = retailerToken,
            )
            return FilterData(
                totalCount = response.totalProductsCount,
                filterSections = response.refinementContainer?.filterSections.orEmpty(),
                refinementContainer = response.refinementContainer,
            )
        }
        val response = fetchFilterSectionsForCategory(filterKeys = filterKeys, retailerToken = retailerToken)
        return FilterData(
            totalCount = response.totalProductsCount,
            filterSections = response.filterSections,
            refinementContainer = response.refinementContainer,
        )
    }

    private fun fetchFilterSectionsForCategory(
        filterKeys: List<String>,
        retailerToken: Token<RETAILER>,
    ): SearchProductsCatNavFilterSectionsResponse = catNavClient.getProductsCatNavFilterSections(
        categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
        retailerToken = retailerToken,
        paginationData = SearchRequestPaginationData(pageNumber = 1L, pageSize = 1L),
        filterKeys = getCatNavFilterKeys(filterKeys),
    )

    private fun fetchFilterSectionsForQuery(
        query: String,
        filterKeys: List<String>,
        retailerToken: Token<RETAILER>,
    ): SearchProductFilterSectionsRpcResponse {
        val requestId = ImpressionsRecorder.generateRequestId()

        val processQueryTextResponse = searchQueryProcessingClient.processQueryText(
            query = query,
            requestId = requestId,
            doQuerySpellCheck = null,
            referrerType = null,
            inputType = null,
        )

        // We must restrict the search results to Faire Source products regardless of any other filters the user might have requested.
        val faireSourceFilterKey = listOf(FAIRE_SOURCE_FILTER_KEY)
        val allFilterKeys = (processQueryTextResponse.inferredFilterKeys + filterKeys + faireSourceFilterKey).distinct()
        val queryProductsRequest = QueryProductsRequest(
            query = processQueryTextResponse.rawQueryText,
            filterKeys = allFilterKeys,
            doQuerySpellCheck = null,
            enableBrandOffFaireQueryRewrite = null,
        )

        return searchProductsClient.fetchProductFilterSections(
            searchSource = SearchSource.QUERY_PRODUCTS_WITH_LEAN_TILES,
            requestId = requestId,
            retailerToken = retailerToken,
            queryProductsRequest = queryProductsRequest,
            processQueryTextResponse = processQueryTextResponse,
        )
    }

    private fun getCatNavFilterKeys(
        filterKeys: List<String>,
    ): List<SupportedCatNavFilterKey> {
        return try {
            filterKeys.map { supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(it) }
        } catch (e: IllegalArgumentException) {
            throw badRequest(e.message)
        }
    }

    private fun resolveFaireSourceShopPagination(
        paginationData: RequestPaginationData?,
    ): Pagination = FaireSourceShopPageSizeResolver.resolve(
        requestedPageNumber = paginationData?.pageNumber,
        requestedPageSize = paginationData?.pageSize,
        defaultPageSize = settings.get(FAIRE_SOURCE_SHOP_PAGE_SIZE),
    )

    private fun getProductContainerDefinition(
        request: GetFaireSourceShopPageFilteredComponentsRequest,
    ): ProductContainerDefinition = request.productContainerDefinition ?: ProductContainerDefinition(
        productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_SHOP_PAGE_PRODUCTS,
        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
    )
}
