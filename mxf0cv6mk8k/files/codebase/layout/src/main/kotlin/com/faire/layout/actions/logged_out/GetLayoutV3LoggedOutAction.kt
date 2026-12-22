package com.faire.layout.actions.logged_out

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.DarkReads
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.attribute_name_pages.AttributeNameSearchQueryResolver
import com.faire.capabilities.CapabilitiesClient
import com.faire.category.CategoryTreeService
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getFirstImageByTags
import com.faire.core.protos.getUniqueDisplayName
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.events.DataFetchIdentifiers
import com.faire.events.ImpressionsRecorder
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.BrandTokenSearchQueryResolver
import com.faire.layout.LoggedOutHomepageCategoriesResponse
import com.faire.layout.discover_page.LoggedOutDiscoverLayoutRenderableProductTiles
import com.faire.layout.homepage.logged_out.LoggedOutHomepageLayoutCompiler
import com.faire.layout.logged_out_store_type_page.LoggedOutStoreTypePageLayoutCompiler
import com.faire.layout.logged_out_store_type_page.LoggedOutStoreTypeProductTileFetcher
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetAttributeNameCategoryPageProductTilesRequest
import com.faire.proto.data.GetLoggedOutRelatedSearchContentRequest
import com.faire.proto.data.GetLoggedOutRelatedSearchContentResponse
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.GetStoreTypePageProductTilesRequest
import com.faire.proto.data.GetStoreTypePageProductTilesResponse
import com.faire.proto.data.LoggedOutHomepageLayoutResponse
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.proto.data.LoggedOutStoreTypePageLayoutResponse
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.UserRole
import com.faire.search.LayoutSearchPageProductTileFetcher
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val MAX_SLUG_LENGTH = 128

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class GetLayoutV3LoggedOutAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val layoutSearchPageProductTileFetcher: LayoutSearchPageProductTileFetcher,
    private val brandTokenSearchQueryResolver: BrandTokenSearchQueryResolver,
    private val categoryTreeService: CategoryTreeService,
    private val loggedOutHomepageLayoutCompiler: LoggedOutHomepageLayoutCompiler,
    private val loggedOutStoreTypePageLayoutCompiler: LoggedOutStoreTypePageLayoutCompiler,
    private val loggedOutStoreTypeProductTileFetcher: LoggedOutStoreTypeProductTileFetcher,
    private val attributeNameSearchQueryResolver: AttributeNameSearchQueryResolver,
    private val capabilitiesClient: CapabilitiesClient,
    private val loggedOutDiscoverLayoutRenderableProductTiles: LoggedOutDiscoverLayoutRenderableProductTiles,
) : WebAction {
    @Post("/api/v3/layout/logged-out/related-search-content")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.LOW)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    fun apiGetLoggedOutRelatedSearchContent(
        @RequestBody request: GetLoggedOutRelatedSearchContentRequest,
    ): GetLoggedOutRelatedSearchContentResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.retailerToken != null) {
            throw forbidden(
                "This endpoint is only for logged out users, " +
                    "logged in retailers should use /api/v3/layout/related-search-queries",
            )
        }
        val query = requireRequestNotNull(request.query) { "Missing search query" }

        return layoutSearchPageProductTileFetcher.getLoggedOutRelatedSearchContent(
            query,
            request.containerName,
        )
    }

    @Post("/api/v3/layout/search-product-tiles")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    fun apiLoggedOutFetchSearchPageProductTiles(
        @RequestBody request: GetSearchPageProductTilesRequest,
    ): GetSearchPageProductTilesResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.retailerToken != null) {
            throw forbidden(
                "This endpoint is only for logged out users, " +
                    "logged in retailers should use /api/v3/layout/search-filtered-components",
            )
        }

        requireRequestNotNull(request.paginationData?.pageNumber) { "Missing pageNumber" }
        requireRequestNotNull(request.paginationData?.pageSize) { "Missing pageSize" }
        val query = request.brandToken?.let { brandTokenSearchQueryResolver.getQuery(it) }
            ?: requireRequestNotNull(request.query) { "Missing search query" }

        val response = layoutSearchPageProductTileFetcher.getSearchProductTiles(
            query = query,
            filterKeys = request.filterKeys,
            pageNumber = request.paginationData!!.pageNumber!!,
            pageSize = request.paginationData!!.pageSize!!,
            doQuerySpellCheck = true,
            returnRetrievalAndRankingDebugInfo = false,
            containerName = request.containerName,
            sessionData = sessionData,
            productSurfaceContainer = request.productContainerDefinition?.productSurfaceContainer,
            productContainerVariant = request.productContainerDefinition?.productContainerVariant,
            referrerType = request.referrerType ?: SearchRequestReferrerType.NONE,
            displayPage = ComponentDisplayPage.DISCOVER_PAGE,
            dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest(),
        )
        if (request.includeRenderableProductTiles != true) return response
        return loggedOutDiscoverLayoutRenderableProductTiles.withRenderableProductTiles(
            response = response,
            sessionData = sessionData,
        )
    }

    /**
     * Wrapper around [apiLoggedOutFetchSearchPageProductTiles] for attribute-name category pages. Instead of a
     * client-supplied query, the query is derived from the category navigation path, product-type slug, and
     * attribute-name slug via [AttributeNameSearchQueryResolver] (the same canonical query the attribute-name
     * image refresher uses); everything else mirrors the search-product-tiles endpoint and the response is the
     * shared [GetSearchPageProductTilesResponse] to ease client migration.
     */
    @Post("/api/v3/layout/search-product-tiles-attribute-name-page")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowPublic = true)
    @MonitorLatency
    @DoNotLogRequest
    fun apiLoggedOutFetchAttributeNameCategoryPageProductTiles(
        @RequestBody request: GetAttributeNameCategoryPageProductTilesRequest,
    ): GetSearchPageProductTilesResponse {
        // @UserSession(allowPublic = true) admits session-less requests, so handle the missing-session case
        // explicitly (a clean 401) rather than letting getOrThrow() surface it as a 500.
        val sessionData = sessionDataProvider.get()
            ?: throw unauthorized("This endpoint requires a session")
        if (!capabilitiesClient.isLoggedOutOrRobotOrFaireWorker(sessionData)) {
            throw notFound(
                "Attribute-name (C5) category pages are only available to logged-out users, bots, and Faire workers",
            )
        }

        val pageNumber = requireRequestNotNull(request.paginationData?.pageNumber) { "Missing pageNumber" }
        val pageSize = requireRequestNotNull(request.paginationData?.pageSize) { "Missing pageSize" }
        requireRequest(pageNumber >= 1) { "pageNumber must be >= 1" }
        requireRequest(pageSize >= 1) { "pageSize must be >= 1" }
        val navigationPathIdentifier = requireRequestNotNull(request.navigationPathIdentifier) {
            "Missing navigationPathIdentifier"
        }
        requireRequest(navigationPathIdentifier.isNotBlank()) { "Blank navigationPathIdentifier" }
        val attributeNameSlug = requireRequestNotNull(request.attributeNameSlug) { "Missing attributeNameSlug" }
        requireRequest(attributeNameSlug.isNotBlank()) { "Blank attributeNameSlug" }

        // The page URL is validated upstream in RealCategoryHomeResource#categoryC4WithAttributeName, so a failure
        // to resolve the query here is unexpected and surfaces as a bad request.
        val query = attributeNameSearchQueryResolver.resolveAttributeNameSearchQuery(
            c4NavigationPath = navigationPathIdentifier,
            attributeNameSlug = attributeNameSlug,
        ) ?: throw badRequest(
            "Could not resolve search query for navigationPathIdentifier: $navigationPathIdentifier",
        )

        return layoutSearchPageProductTileFetcher.getSearchProductTiles(
            query = query,
            filterKeys = request.filterKeys,
            pageNumber = pageNumber,
            pageSize = pageSize,
            doQuerySpellCheck = true,
            returnRetrievalAndRankingDebugInfo = false,
            containerName = request.containerName,
            sessionData = sessionData,
            productSurfaceContainer = request.productContainerDefinition?.productSurfaceContainer,
            productContainerVariant = request.productContainerDefinition?.productContainerVariant,
            referrerType = request.referrerType ?: SearchRequestReferrerType.NONE,
            displayPage = ComponentDisplayPage.CATEGORY_PAGE,
            dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest(),
            // The query is derived from the (English) page URL, which is validated upstream in
            // RealCategoryHomeResource#categoryC4WithAttributeName, so it is always English regardless of the
            // session locale and must not be translated.
            skipQueryTranslation = true,
        )
    }

    @Get("/api/v3/layout/logged-out/homepage")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    fun apiGetLoggedOutHomepage(): LoggedOutHomepageLayoutResponse {
        val requestId = ImpressionsRecorder.generateRequestId()
        val layoutElements = loggedOutHomepageLayoutCompiler.getLayoutElements(
            requestId = requestId,
        )
        return LoggedOutHomepageLayoutResponse(
            layoutElements = layoutElements,
            requestId = requestId,
        )
    }

    @Get("/api/v3/layout/logged-out/homepage-categories")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    fun apiLoggedOutHomepageCategories(): LoggedOutHomepageCategoriesResponse {
        val categoryTree = categoryTreeService.getTree()

        val exploreCategoryItemList = categoryTree.generalCategories
            .filter { it.treeLevel == 1 && it.getFirstImageByTags(listOf(SQUARE_CATEGORY_IMAGE_TAG)) != null }
            .map { category ->
                LoggedOutHomepageCategoriesResponse.CategoryItem(
                    categoryName = category.getUniqueDisplayName(),
                    categoryImage = category.getFirstImageByTags(listOf(SQUARE_CATEGORY_IMAGE_TAG)),
                    categoryLink = "/category/${category.urlId}",
                )
            }

        return LoggedOutHomepageCategoriesResponse(categoryItems = exploreCategoryItemList)
    }

    @Post("/api/v3/layout/logged-out/store-type-page")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @LogRequest
    fun apiLoggedOutStoreTypePage(
        @RequestBody request: LoggedOutStoreTypePageLayoutRequest,
    ): LoggedOutStoreTypePageLayoutResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.retailerToken != null) {
            throw forbidden("This endpoint is only for logged out users")
        }
        requireRequestNotNull(request.googleStoreTypeSlug?.takeIf { it.isNotBlank() }) {
            "Missing googleStoreTypeSlug"
        }
        requireRequest(request.googleStoreTypeSlug!!.length <= MAX_SLUG_LENGTH) {
            "googleStoreTypeSlug exceeds maximum length"
        }

        val requestId = ImpressionsRecorder.generateRequestId()
        val layoutElements = loggedOutStoreTypePageLayoutCompiler.getLayoutElements(
            request = request,
            requestId = requestId,
        )
        return LoggedOutStoreTypePageLayoutResponse(
            layoutElements = layoutElements,
            requestId = requestId,
        )
    }

    @Post("/api/v3/layout/logged-out/store-type-page/product-tiles")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @EnableInputValidation
    @LogRequest
    fun apiLoggedOutFetchStoreTypePageProductTiles(
        @RequestBody request: GetStoreTypePageProductTilesRequest,
    ): GetStoreTypePageProductTilesResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.retailerToken != null) {
            throw forbidden("This endpoint is only for logged out users")
        }
        requireRequest(request.googleStoreTypeSlug!!.isNotBlank()) {
            "googleStoreTypeSlug must not be blank"
        }
        requireRequest(request.googleStoreTypeSlug!!.length <= MAX_SLUG_LENGTH) {
            "googleStoreTypeSlug exceeds maximum length"
        }
        val pageNumber = requireRequestNotNull(request.paginationData!!.pageNumber) { "Missing pageNumber" }
        val pageSize = requireRequestNotNull(request.paginationData!!.pageSize) { "Missing pageSize" }

        return loggedOutStoreTypeProductTileFetcher.fetchStoreTypePageProductTiles(
            googleStoreTypeSlug = request.googleStoreTypeSlug!!,
            pageNumber = pageNumber,
            pageSize = pageSize,
            containerName = request.containerName,
            sessionData = sessionData,
            productSurfaceContainer = request.productContainerDefinition?.productSurfaceContainer,
            productContainerVariant = request.productContainerDefinition?.productContainerVariant,
        )
    }
}
