package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewRestartService
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.RestartMsrpReviewsRequest
import com.faire.proto.pricing_parity.msrp_review.RestartMsrpReviewsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class RestartMsrpReviewsAction @Inject constructor(
    private val msrpReviewRestartService: MsrpReviewRestartService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/catalogs/admin/msrp-review-audits/{token}/restart-reviews")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    @DoNotLogRequest
    fun restartMsrpReviews(
        @PathParam("token") token: Token<MSRP_REVIEW_AUDIT>,
        @RequestBody request: RestartMsrpReviewsRequest,
    ): RestartMsrpReviewsResponse {
        val reviewerToken = sessionDataProvider.getOrThrow().userToken ?: throw unauthorized()
        msrpReviewRestartService.restartReviews(reviewerToken, token, request.msrpReviewItems)
        return RestartMsrpReviewsResponse()
    }
}
