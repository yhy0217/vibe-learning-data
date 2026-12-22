package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpInitialReviewService
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForInitialReviewRequest
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForInitialReviewResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class ClaimMsrpItemsForInitialReviewAction @Inject constructor(
    private val msrpInitialReviewService: MsrpInitialReviewService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/catalogs/admin/msrp-reviews/claim-items-for-initial-review")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING])
    @RequiredCapabilities([CapabilityEnum.INITIALLY_REVIEW_MSRP_PRICING])
    @LogRequest
    fun claimMsrpItemsForInitialReview(
        @RequestBody request: ClaimMsrpItemsForInitialReviewRequest,
    ): ClaimMsrpItemsForInitialReviewResponse {
        val reviewerToken = sessionDataProvider.getOrThrow().userToken ?: throw unauthorized()
        val startOfDayMillis = request.startOfDayMillis ?: throw badRequest("startOfDayMillis is required")
        return msrpInitialReviewService.assignItemsForInitialReview(
            reviewerToken = reviewerToken,
            startOfTodayForReviewer = DateTime(startOfDayMillis),
        )
    }
}
