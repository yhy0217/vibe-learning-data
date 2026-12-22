package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.DismissSearchSuggestionRequest
import com.faire.proto.data.DismissSearchSuggestionResponse
import com.faire.proto.data.GetLayoutV3SearchRecommendedQueriesResponse
import com.faire.proto.data.GetLayoutV3SearchSuggestionsRequest
import com.faire.proto.data.GetLayoutV3SearchSuggestionsResponse
import com.faire.proto.data.GetSearchSuggestionsEmptyPageResponse
import com.faire.proto.data.UserRole
import com.faire.search.QuerySuggestionsClient
import com.faire.search_suggestions.SearchSuggestionsEmptyPageFetcher
import com.faire.search_suggestions.SearchSuggestionsEmptyPageRecorder
import com.faire.search_suggestions.SearchSuggestionsLayoutFetcher
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Delete
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val MAX_SUGGESTIONS_QUERY_LENGTH = 200

@Singleton
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@OpenForTesting
internal class GetLayoutV3SearchSuggestionsEmptyPageAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val searchSuggestionsEmptyPageFetcher: SearchSuggestionsEmptyPageFetcher,
    private val searchSuggestionsEmptyPageRecorder: SearchSuggestionsEmptyPageRecorder,
    private val searchSuggestionsLayoutFetcher: SearchSuggestionsLayoutFetcher,
    private val querySuggestionsClient: QuerySuggestionsClient,
    private val env: Env,
) : WebAction {

    @Get("/api/v3/layout/search/empty-page-suggestions/{retailer_token}")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.NORMAL)
    @MonitorLatency
    fun apiGetLayoutV3SearchSuggestionsEmptyPage(
        @PathParam("retailer_token") retailerToken: String,
    ): GetSearchSuggestionsEmptyPageResponse {
        val sessionRetailerToken = sessionDataProvider.getOrThrow().retailerToken
            ?: throw forbidden("No retailer in session")
        if (retailerToken != sessionRetailerToken.id) {
            throw forbidden("Retailer token does not match session retailer")
        }
        return searchSuggestionsEmptyPageFetcher.getSearchSuggestionsEmptyPage(retailerToken.toToken())
    }

    @Post("/api/v3/layout/search/empty-page-suggestions")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.NORMAL)
    @MonitorLatency
    @DoNotLogRequest
    fun apiDismissLayoutV3SearchSuggestions(
        @RequestBody request: DismissSearchSuggestionRequest,
    ): DismissSearchSuggestionResponse {
        return dismissSearchSuggestion(request)
    }

    @Delete("/api/v3/layout/search/suggestions")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.CRITICAL)
    @MonitorLatency
    fun apiDismissLayoutV3SearchSuggestionsItem(
        @RequestBody request: DismissSearchSuggestionRequest,
    ): DismissSearchSuggestionResponse {
        return dismissSearchSuggestion(request)
    }

    private fun dismissSearchSuggestion(request: DismissSearchSuggestionRequest): DismissSearchSuggestionResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        requireNotNull(sessionData.retailerToken) {
            "Only retailers can dismiss search suggestions"
        }
        if (sessionData.isEmployeeImpersonating && !env.isLocal) {
            throw badRequest(
                "Can't dismiss recent suggestions when impersonating in an environment that isn't Development/Sandbox/Test",
            )
        }
        val brandToken = request.dismissBrand?.brandToken
        if (brandToken != null) {
            searchSuggestionsEmptyPageRecorder.dismissVisitedBrand(sessionData.retailerToken!!, brandToken.toToken())
        }
        val searchTerm = request.dismissSearch?.query
        if (searchTerm != null) {
            searchSuggestionsEmptyPageRecorder.dismissRecentSearch(searchTerm)
        }
        return DismissSearchSuggestionResponse()
    }

    @Get("/api/v3/layout/search/suggestions-placeholder")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.NORMAL)
    @MonitorLatency
    fun apiGetLayoutV3SearchRecommendedQueries(): GetLayoutV3SearchRecommendedQueriesResponse {
        val recommendedQueries = querySuggestionsClient.getSearchRecommendations()
            .searchRecommendations
            .mapNotNull { it.name }
        return GetLayoutV3SearchRecommendedQueriesResponse(recommendedQueries = recommendedQueries)
    }

    /**
     * Returns search suggestions for the given query.
     *
     * When query is empty/null → Returns empty state suggestions
     * When query is provided → Returns typeahead suggestions with heterogeneous ordering and metadata
     */
    @Post("/api/v3/layout/search/suggestions")
    @UserSession(allowedRoles = [UserRole.ALL])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.CRITICAL)
    @MonitorLatency
    @DoNotLogRequest
    fun apiGetLayoutV3SearchSuggestions(
        @RequestBody request: GetLayoutV3SearchSuggestionsRequest,
    ): GetLayoutV3SearchSuggestionsResponse {
        if (request.query.orEmpty().length > MAX_SUGGESTIONS_QUERY_LENGTH) {
            throw badRequest("query is too long")
        }

        val sessionData = sessionDataProvider.getOrThrow()
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return GetLayoutV3SearchSuggestionsResponse()

        return searchSuggestionsLayoutFetcher.getSuggestions(
            retailerToken = retailerSessionData.retailerToken,
            request = request,
        )
    }
}
