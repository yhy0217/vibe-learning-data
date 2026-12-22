package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.DarkReads
import com.faire.api.requireRequestNotNull
import com.faire.category.CategoryPageNavigationTreeProvider
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CategoryPageLayoutRequestNormalizer
import com.faire.layout.category_page.CategoryPageLayoutFetcher
import com.faire.layout.category_page.SDUIFilterFetcher
import com.faire.layout.category_page.grid.CategoryPageGridLayoutFetcher
import com.faire.layout.category_page.utils.CategoryPageSubheaderProvider
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageLayoutCompiler
import com.faire.layout.services.GetLayoutServiceSDUIFilteredComponentsRequest
import com.faire.layout.util.BrowsePageContentUtil
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.misk.PathParamUrlDecoded
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutResponse
import com.faire.proto.data.GetCategoryPageSDUIRefinementsRequest
import com.faire.proto.data.GetCategoryPageSDUIRefinementsResponse
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.GetSDUIFiltersRequest
import com.faire.proto.data.GetSDUIFiltersResponse
import com.faire.proto.data.NavigationTree
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.search.BrandsCatNavClient
import com.faire.search.ProductsCatNavClient
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.faire.search.searcher.SelectedKeyCounter
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val browseLogger = Logger.getLogger(ProductArea.CATEGORY_RESULTS)

@Singleton
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal open class LayoutBrowseAndCategoryPageAction @Inject constructor(
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val categoryPageNavigationTreeProvider: CategoryPageNavigationTreeProvider,
    private val categoryPageLayoutFetcher: CategoryPageLayoutFetcher,
    private val loggedOutCategoryPageLayoutCompiler: LoggedOutCategoryPageLayoutCompiler,
    private val categoryPageLayoutRequestNormalizer: CategoryPageLayoutRequestNormalizer,
    private val layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>,
    private val browsePageContentUtil: BrowsePageContentUtil,
    private val categoryPageSubheaderProvider: CategoryPageSubheaderProvider,
    private val sessionDataProvider: SessionDataProvider,
    private val sduiFilterFetcher: SDUIFilterFetcher,
    private val categoryPageGridFetcher: CategoryPageGridLayoutFetcher,
    private val navigationTreeService: NavigationTreeService,
    private val supportedCatNavFilterKeyFactory: SupportedCatNavFilterKeyFactory,
    private val productsCatNavClient: ProductsCatNavClient,
    private val brandsCatNavClient: BrandsCatNavClient,
) : WebAction {
    @Post("/api/v3/layout/category-page")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DarkReads
    @LogRequest
    open fun categoryPage(
        @RequestBody request: CategoryPageLayoutRequest,
    ): CategoryPageLayoutResponse {
        val requestId = ImpressionsRecorder.generateRequestId()
        val normalizedRequest = categoryPageLayoutRequestNormalizer.normalize(
            request = request,
            getNavigationTree = { layoutCompilerContextProvider.get().navigationTree },
        )

        val layoutElements = if (retailerTokenProvider.getIfInScope() != null) {
            categoryPageLayoutFetcher.getElements(normalizedRequest, requestId)
        } else {
            loggedOutCategoryPageLayoutCompiler.getLayoutElements(
                requestId = requestId,
                request = normalizedRequest,
                secondaryIdentifier = normalizedRequest.pathIdentifier,
            )
        }

        val subheader = normalizedRequest.pathIdentifier?.let { pathIdentifier ->
            categoryPageSubheaderProvider.getSubHeader(pathIdentifier = pathIdentifier)
        }

        return CategoryPageLayoutResponse(
            layoutElements = layoutElements,
            requestId = requestId,
            // Temporary solution for backend-driven category page headers before we switch to SDUI
            subheader = subheader,
        )
    }

    /**
     * Mirrors the monolith's `GET /api/v2/layout/navigation-tree`
     * ([com.faire.layout.LayoutApiV2.getCategoryPageNavigationTree]).
     */
    @Get("/api/v3/layout/navigation-tree")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.CRITICAL)
    open fun getCategoryPageNavigationTree(
        @QueryParam("navigation_path") navigationPath: String?,
    ): NavigationTree {
        if (navigationPath == null) return NavigationTree()

        return categoryPageNavigationTreeProvider.getNavigationTreeByNavigationPath(navigationPath) ?: NavigationTree()
    }

    @Get("/api/v3/layout/browse")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DarkReads
    open fun browsePage(
        @QueryParam("navigation_path") navigationPath: String?,
        @QueryParam("filter_keys") filterKeys: List<String>?,
        @QueryParam("freshly_enrolled_insider") freshlyEnrolledInsider: Boolean? = null,
    ): ViewLayout {
        return browsePageContentUtil.fetchSDUIBrowsePage(
            navigationPath = navigationPath,
            filterKeys = filterKeys,
            logger = browseLogger,
            freshlyEnrolledInsider = freshlyEnrolledInsider ?: false,
        )
    }

    @Get("/api/v3/layout/browse-page/{navigationPath}/{placement}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DarkReads
    open fun browsePageByPlacement(
        @PathParamUrlDecoded("navigationPath") navigationPath: String,
        @PathParam placement: ViewLayoutPlacement,
        @QueryParam("filter_keys") filterKeys: List<String>?,
        @Suppress("unused") @QueryParam("version") version: Int?,
        @QueryParam("freshly_enrolled_insider") freshlyEnrolledInsider: Boolean? = null,
    ): ViewLayout {
        return browsePageContentUtil.fetchSDUIBrowsePage(
            navigationPath = navigationPath,
            filterKeys = filterKeys,
            logger = browseLogger,
            placement = placement,
            freshlyEnrolledInsider = freshlyEnrolledInsider ?: false,
        )
    }

    @Post("/api/v3/layout/filtered-components")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    @DoNotLogRequest
    open fun apiFetchSDUIFilteredComponents(
        @RequestBody request: GetSDUIFilteredComponentsRequest,
    ): GetSDUIFilteredComponentsResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: return GetSDUIFilteredComponentsResponse()

        return fetchSDUIFilteredComponents(
            GetLayoutServiceSDUIFilteredComponentsRequest(
                retailerToken = retailerToken.id,
                request = request,
            ),
        )
    }

    open fun fetchSDUIFilteredComponents(
        request: GetLayoutServiceSDUIFilteredComponentsRequest,
    ): GetSDUIFilteredComponentsResponse {
        return categoryPageGridFetcher.getFilteredComponents(
            request = requireRequestNotNull(request.request) { "Missing request body" },
        )
    }

    /**
     * This endpoint retrieves filter sections based on the provided request for Cat Nav and Hub pages.
     *
     * @param request The request object containing the necessary parameters to fetch filters.
     * @return A GetSDUIFiltersResponse object containing the filter sections.
     */
    @Post("/api/v3/layout/filters")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    @DoNotLogRequest
    open fun apiGetSDUIFilters(
        @RequestBody request: GetSDUIFiltersRequest,
    ): GetSDUIFiltersResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: return GetSDUIFiltersResponse()
        return getSDUIFilters(retailerToken, request)
    }

    open fun getSDUIFilters(retailerToken: Token<RETAILER>, request: GetSDUIFiltersRequest): GetSDUIFiltersResponse {
        return sduiFilterFetcher.getSDUIFilters(retailerToken = retailerToken, request = request)
    }

    /**
     * Action for retrieving SDUI refinements for category pages.
     *
     * Mirrors the search-refinements endpoint, splitting refinements into a menu (sidebar) and a
     * bar (horizontal pills above results). The category is identified by its navigation path.
     */
    @Post("/api/v3/layout/category-refinements")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    open fun apiGetCategoryPageSDUIRefinements(
        @RequestBody request: GetCategoryPageSDUIRefinementsRequest,
    ): GetCategoryPageSDUIRefinementsResponse {
        val navigationPath = requireRequestNotNull(request.navigationPath) { "Missing navigationPath" }
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken

        // Brand-based categories (e.g. "New Brands") are served by the brand cat-nav RPC; product-based
        // categories by the product cat-nav RPC. Refinement pills/sections on either path are only populated
        // for retailers, so the menu/bar come back empty for everyone else.
        val category = navigationTreeService.getTree().findCategoryByPathIdentifier(navigationPath)
        val (refinementContainer, totalResultsCount, formattedTotalCount) = if (category?.isProductBased == true) {
            // Product-based categories validate and convert filter keys to SupportedCatNavFilterKey.
            val sanitizedFilterKeys = try {
                request.filterKeys.map { supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(it) }
            } catch (e: IllegalArgumentException) {
                throw badRequest(e.message)
            }
            val response = productsCatNavClient.getProductsCatNavFilterSections(
                categoryPathIdentifier = navigationPath,
                retailerToken = retailerToken,
                filterKeys = sanitizedFilterKeys,
            )
            Triple(
                response.refinementContainer ?: RefinementContainer(),
                response.totalProductsCount,
                response.formattedTotalProductsCount,
            )
        } else {
            // Brand-based categories pass raw filter keys directly, matching v2/search/brands behavior.
            val response = brandsCatNavClient.getBrandsCatNavFilterSections(
                categoryPathIdentifier = navigationPath,
                retailerToken = retailerToken,
                filterKeys = request.filterKeys,
            )
            Triple(
                response.refinementContainer ?: RefinementContainer(),
                response.totalBrandsCount,
                response.formattedTotalBrandsCount,
            )
        }

        val menuAndBar = SduiRefinementResponseBuilder.build(refinementContainer)

        return GetCategoryPageSDUIRefinementsResponse(
            menu = menuAndBar.menu,
            bar = menuAndBar.bar,
            formattedTotalProductsCount = formattedTotalCount,
            totalProductsCount = totalResultsCount,
            selectedKeyCount = SelectedKeyCounter.countSelectedKeys(
                refinementContainer.refinementSections,
                refinementContainer.refinementPills,
            ),
        )
    }
}
