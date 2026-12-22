package com.faire.layout.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.TREND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.TrendDetailsPageLayoutRequest
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.testing.OpenForTesting
import com.faire.trends.LayoutSDUITrendPageFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.TRENDS)
internal class GetLayoutV3TrendsAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val layoutSDUITrendPageFetcher: LayoutSDUITrendPageFetcher,
) : WebAction {
    @Post("/api/v3/layout/trend-details-page")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.EXTRA_LOW)
    @LogRequest
    fun apiTrendDetailsPageLayout(@RequestBody request: TrendDetailsPageLayoutRequest): ViewLayout {
        val sessionData = sessionDataProvider.get() ?: throw notFound()
        val retailerToken = sessionData.retailerToken

        val trendTokenString = requireRequestNotNull(request.trendToken) { "trendToken is required" }
        requireRequest(trendTokenString.isValidTokenOf(TREND)) { "trendToken must be a valid token" }

        return layoutSDUITrendPageFetcher.getTrendDetailsPage(
            trendToken = trendTokenString.toToken(),
            retailerToken = retailerToken,
        )
    }
}
