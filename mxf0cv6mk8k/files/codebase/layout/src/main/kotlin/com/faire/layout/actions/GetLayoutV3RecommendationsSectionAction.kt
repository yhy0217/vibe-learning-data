package com.faire.layout.actions

import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.recommendations.LayoutRecommendationSectionFetcher
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetLayoutRecommendationSectionRequest
import com.faire.proto.data.GetLayoutRecommendationSectionResponse
import com.faire.proto.data.UserRole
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

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@OpenForTesting
internal class GetLayoutV3RecommendationsSectionAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val layoutRecommendationSectionFetcher: LayoutRecommendationSectionFetcher,
) : WebAction {

    @Post("/api/v3/layout/recommendations")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.LOW)
    @MonitorLatency
    @LogRequest
    fun getLayoutRecommendationsSection(
        @RequestBody request: GetLayoutRecommendationSectionRequest,
    ): GetLayoutRecommendationSectionResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        return layoutRecommendationSectionFetcher.getRecommendationSection(
            request = request,
            retailerToken = sessionData.retailerToken,
        )
    }
}
