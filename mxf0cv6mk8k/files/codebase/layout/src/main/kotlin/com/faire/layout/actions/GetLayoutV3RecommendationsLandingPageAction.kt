package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.events.ImpressionsRecorder
import com.faire.layout.recommendations.landing.RecommendationResolutionService
import com.faire.layout.recommendations.landing.RecommendationsLandingPageLayoutBuilder
import com.faire.layout.recommendations.landing.RecommendationsLandingPageRateLimiter
import com.faire.layout.recommendations.landing.RecommendationsLandingPageTypeResolver
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@OpenForTesting
internal class GetLayoutV3RecommendationsLandingPageAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val rateLimiter: RecommendationsLandingPageRateLimiter,
    private val recommendationResolutionService: RecommendationResolutionService,
    private val landingPageLayoutBuilder: RecommendationsLandingPageLayoutBuilder,
) : WebAction {
    @Get("/api/v3/layout/recommendations-landing-page")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.NORMAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun getRecommendationsLandingPage(
        @QueryParam("type") type: String,
        @QueryParam("seedToken") seedToken: String?,
    ): ViewLayout {
        val recommendationsLandingPageType = RecommendationsLandingPageTypeResolver.parseRecommendationsLandingPageType(type)
            ?: throw badRequest("Unable to resolve recommendation type", fieldName = "type")
        val seedProductToken = parseSeedToken(seedToken)
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.getOrThrow())
            ?: throw badRequest("Retailer is not present")
        val retailerToken = retailerSessionData.retailerToken
        rateLimiter.rateLimitRequests(retailerToken = retailerToken, type = recommendationsLandingPageType)
        val requestId = ImpressionsRecorder.generateRequestId()

        val productTokens = recommendationResolutionService.resolveProductTokens(
            retailerToken = retailerToken,
            type = recommendationsLandingPageType,
            seedToken = seedProductToken,
            requestId = requestId,
        )

        return landingPageLayoutBuilder.buildViewLayout(
            retailerSessionData = retailerSessionData,
            type = recommendationsLandingPageType,
            productTokens = productTokens,
            requestId = requestId,
            requestString = listOfNotNull("type=${recommendationsLandingPageType.name}", seedProductToken?.let { "seedToken=${it.id}" })
                .joinToString("&"),
        )
    }

    private fun parseSeedToken(seedToken: String?): Token<PRODUCT>? {
        if (seedToken.isNullOrBlank()) return null
        return seedToken.toTokenOrNull<PRODUCT>()
            ?: throw badRequest("Unable to resolve seed product token", fieldName = "seedToken")
    }
}
