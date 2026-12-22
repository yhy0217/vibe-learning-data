package com.faire.layout.actions

import com.faire.api.DarkReads
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.events.DataFetchIdentifiers
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetSearchPageSDUIFiltersRequest
import com.faire.proto.data.GetSearchPageSDUIFiltersResponse
import com.faire.proto.data.GetSearchPageSDUIRefinementsRequest
import com.faire.proto.data.GetSearchPageSDUIRefinementsResponse
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.search.LayoutSDUISearchPageFetcher
import com.faire.search.LayoutSDUISearchPageStreamingFetcher
import com.faire.search.settings.ProductTileGridSettings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import com.faire.webserver.RecordSettingAccess
import com.squareup.wire.MessageSink
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import misk.web.sse.ServerSentEvent

@Singleton
@TagProductArea(ProductArea.SEARCH)
@OpenForTesting
internal class GetLayoutV3SearchPageAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val layoutSDUISearchPageFetcher: LayoutSDUISearchPageFetcher,
    private val layoutSDUISearchPageStreamingFetcher: LayoutSDUISearchPageStreamingFetcher,
    private val productTileGridSettings: ProductTileGridSettings,
    private val clock: Clock,
) : WebAction {
    @Post("/api/v3/layout/search-filtered-components")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    @RecordSettingAccess("SEARCH_QUERY_PREFETCH_XP_261015")
    @RecordSettingAccess("FE_SEARCH_FILTER_APPLY_PREFETCH_XP_260831")
    fun apiFetchSearchPageSDUIFilteredComponents(
        @RequestBody request: GetSearchPageSDUIFilteredComponentsRequest,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        productTileGridSettings.startRecording()
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken
            ?: return GetSearchPageSDUIFilteredComponentsResponse()
        requireRequestNotNull(request.paginationData?.pageNumber) { "Missing pageNumber" }

        val pageIdentifier = request.pageIdentifier
        val (query, missionToken) = resolveSearchIdentifier(
            query = pageIdentifier?.searchQuery?.query,
            missionToken = pageIdentifier?.searchMission?.missionToken,
        )

        val requestStartedAtNanos = clock.nanoTime()
        return layoutSDUISearchPageFetcher.getSearchFilteredComponents(
            sessionData = sessionData,
            retailerToken = retailerToken,
            query = query,
            filterKeys = request.filterKeys,
            pageNumber = request.paginationData!!.pageNumber!!,
            returnRetrievalAndRankingDebugInfo = request.returnRetrievalAndRankingDebugInfo ?: false,
            containerName = request.containerName,
            doQuerySpellCheck = request.doQuerySpellCheck,
            referrerType = request.referrerType,
            inputType = request.inputType,
            enableBrandOffFaireQueryRewrite = request.enableBrandOffFaireQueryRewrite,
            imageId = request.imageId,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            missionToken = missionToken,
            dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest(),
            requestStartedAtNanos = requestStartedAtNanos,
        )
    }

    @Post("/api/v3/layout/search-filters")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    fun apiGetSearchPageSDUIFilters(
        @RequestBody request: GetSearchPageSDUIFiltersRequest,
    ): GetSearchPageSDUIFiltersResponse {
        val (query, missionToken) = resolveSearchIdentifier(request.query, request.missionToken)
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken

        val filtersResponse = layoutSDUISearchPageFetcher.getSearchFilters(
            query = query,
            missionToken = missionToken,
            filterKeys = request.filterKeys,
            retailerToken = retailerToken,
            doQuerySpellCheck = request.doQuerySpellCheck,
            enableBrandOffFaireQueryRewrite = request.enableBrandOffFaireQueryRewrite,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            request = request,
            dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest(),
        )

        return GetSearchPageSDUIFiltersResponse(
            filterSections = filtersResponse.refinementContainer.filterSections,
            searchFilterPills = filtersResponse.searchFilterPills,
            formattedTotalProductsCount = filtersResponse.formattedTotalProductsCount,
        )
    }

    /**
     * Action for retrieving SDUI refinements for search pages.
     *
     * Uses RefinementSection-based responses instead of FilterSection.
     * This is the successor to the search-filters endpoint.
     */
    @Post("/api/v3/layout/search-refinements")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    @RecordSettingAccess("SEARCH_QUERY_PREFETCH_XP_261015")
    @RecordSettingAccess("FE_SEARCH_FILTER_APPLY_PREFETCH_XP_260831")
    fun apiGetSearchPageSDUIRefinements(
        @RequestBody request: GetSearchPageSDUIRefinementsRequest,
    ): GetSearchPageSDUIRefinementsResponse {
        val (query, missionToken) = resolveSearchIdentifier(request.query, request.missionToken)
        val sessionData = sessionDataProvider.getOrThrow()

        val filtersRequest = GetSearchPageSDUIFiltersRequest(
            query = request.query,
            missionToken = request.missionToken,
            filterKeys = request.filterKeys,
            doQuerySpellCheck = request.doQuerySpellCheck,
            enableBrandOffFaireQueryRewrite = request.enableBrandOffFaireQueryRewrite,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
        )

        val filtersResponse = layoutSDUISearchPageFetcher.getSearchFilters(
            query = query,
            missionToken = missionToken,
            filterKeys = request.filterKeys,
            retailerToken = sessionData.retailerToken,
            doQuerySpellCheck = request.doQuerySpellCheck,
            enableBrandOffFaireQueryRewrite = request.enableBrandOffFaireQueryRewrite,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            request = filtersRequest,
            dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest(),
        )

        val menuAndBar = SduiRefinementResponseBuilder.build(filtersResponse.refinementContainer)

        return GetSearchPageSDUIRefinementsResponse(
            menu = menuAndBar.menu,
            bar = menuAndBar.bar,
            formattedTotalProductsCount = filtersResponse.formattedTotalProductsCount,
            totalProductsCount = filtersResponse.totalProductsCount,
            selectedKeyCount = filtersResponse.selectedKeyCount,
        )
    }

    @Post("/api/v3/layout/search-stream")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.SERVER_EVENT_STREAM)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    @RecordSettingAccess("SEARCH_QUERY_PREFETCH_XP_261015")
    @RecordSettingAccess("FE_SEARCH_FILTER_APPLY_PREFETCH_XP_260831")
    fun apiFetchSearchPageSDUIStream(
        @RequestBody request: GetSearchPageSDUIFilteredComponentsRequest,
        sink: MessageSink<ServerSentEvent>,
    ) {
        val validatedRequest = layoutSDUISearchPageStreamingFetcher.validateRequest(request) ?: return

        productTileGridSettings.startRecording()
        val requestStartedAtNanos = clock.nanoTime()
        layoutSDUISearchPageStreamingFetcher.streamSearchPage(
            request = request,
            sessionData = validatedRequest.sessionData,
            retailerToken = validatedRequest.retailerToken,
            query = validatedRequest.query,
            missionToken = validatedRequest.missionToken,
            sink = sink,
            requestStartedAtNanos = requestStartedAtNanos,
        )
    }

    @Get("/api/v3/layout/search/view-layout/{placement}")
    @DarkReads
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    fun apiGetSearchPageSDUIViewLayout(
        @QueryParam("query") query: String?,
        @QueryParam("mission") missionToken: String?,
        @PathParam("placement") placement: ViewLayoutPlacement,
    ): ViewLayout {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.retailerToken == null) return ViewLayout()

        return layoutSDUISearchPageFetcher.getViewLayoutByPosition(
            viewLayoutPlacement = placement,
            query = query,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            sessionData = sessionData,
            missionToken = missionToken,
        )
    }

    private data class SearchIdentifier(
        val query: String,
        val missionToken: String?,
    )

    private fun resolveSearchIdentifier(
        query: String?,
        missionToken: String?,
    ): SearchIdentifier = when {
        query != null -> SearchIdentifier(
            query = requireRequestNotNullOrBlank(query) { "Search query must not be blank" },
            missionToken = null,
        )
        missionToken != null -> SearchIdentifier(query = "", missionToken = missionToken)
        else -> throw IllegalArgumentException("Must provide either query or missionToken")
    }
}
