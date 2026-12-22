package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.common.toValidatedRequiredToken
import com.faire.api.requireRequestNotNull
import com.faire.brand_page_search_suggestions.BrandPageSearchSuggestionsLayoutFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.LayoutSearchSuggestionSettings.DISABLE_BRAND_PAGE_SEARCH_SUGGESTIONS_260311
import com.faire.misk.ratelimit.RateLimit
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetLayoutV3BrandPageSearchSuggestionsRequest
import com.faire.proto.data.GetLayoutV3BrandPageSearchSuggestionsResponse
import com.faire.proto.data.UserRole
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.search.FaireSourceSuggestionCorpus
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import java.util.concurrent.TimeUnit

private const val MAX_QUERY_LENGTH = 200

@Singleton
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
@OpenForTesting
internal class GetLayoutV3BrandPageSearchSuggestionsAction @Inject constructor(
    private val brandPageSearchSuggestionsLayoutFetcher: BrandPageSearchSuggestionsLayoutFetcher,
    private val settings: Settings,
) : WebAction {

    @Post("/api/v3/layout/brand-page-search/suggestions")
    @UserSession(allowedRoles = [UserRole.ALL])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.LOW)
    @MonitorLatency
    @RateLimit(
        allowedCount = 120,
        time = 1,
        timeUnit = TimeUnit.MINUTES,
        // TODO(jeff) - Move to APPROX_GLOBAL_IN_MEMORY when we properly support variable number of pods
        type = RateLimitConfiguration.RateLimiterType.GLOBAL_REDIS,
    )
    @DoNotLogRequest
    fun apiGetLayoutV3BrandPageSearchSuggestions(
        @RequestBody request: GetLayoutV3BrandPageSearchSuggestionsRequest,
    ): GetLayoutV3BrandPageSearchSuggestionsResponse {
        if (settings.get(DISABLE_BRAND_PAGE_SEARCH_SUGGESTIONS_260311)) {
            return GetLayoutV3BrandPageSearchSuggestionsResponse()
        }

        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedRequiredToken<BRAND>()) { "brandToken is required" }
        return getSuggestions(brandToken = brandToken, query = request.query.orEmpty())
    }

    /**
     * Faire Source is not a real brand, so the shop must not send a client brandToken. This endpoint
     * always serves the reserved corpus key [FaireSourceSuggestionCorpus.BRAND_TOKEN].
     */
    @Post("/api/v3/layout/faire-source-shop/suggestions")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.LOW)
    @MonitorLatency
    @RateLimit(
        allowedCount = 120,
        time = 1,
        timeUnit = TimeUnit.MINUTES,
        // TODO(jeff) - Move to APPROX_GLOBAL_IN_MEMORY when we properly support variable number of pods
        type = RateLimitConfiguration.RateLimiterType.GLOBAL_REDIS,
    )
    @DoNotLogRequest
    fun apiGetLayoutV3FaireSourceShopSearchSuggestions(
        @RequestBody request: GetLayoutV3BrandPageSearchSuggestionsRequest,
    ): GetLayoutV3BrandPageSearchSuggestionsResponse {
        return getSuggestions(
            brandToken = FaireSourceSuggestionCorpus.BRAND_TOKEN,
            query = request.query.orEmpty(),
        )
    }

    private fun getSuggestions(
        brandToken: Token<BRAND>,
        query: String,
    ): GetLayoutV3BrandPageSearchSuggestionsResponse {
        if (settings.get(DISABLE_BRAND_PAGE_SEARCH_SUGGESTIONS_260311)) {
            return GetLayoutV3BrandPageSearchSuggestionsResponse()
        }
        if (query.length > MAX_QUERY_LENGTH) throw badRequest("query is too long")

        return brandPageSearchSuggestionsLayoutFetcher.getSuggestions(
            brandToken = brandToken,
            query = query,
        )
    }
}
