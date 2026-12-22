package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpQaReviewService
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpQaReviewOfItemsRequest
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpQaReviewOfItemsResponse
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

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class SubmitMsrpQaReviewOfItemsAction @Inject constructor(
    private val msrpQaReviewService: MsrpQaReviewService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/catalogs/admin/msrp-reviews/submit-qa-review-of-items")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.QA_REVIEWER_OF_MSRP_PRICING])
    @RequiredCapabilities([CapabilityEnum.QA_MSRP_PRICING])
    @DoNotLogRequest
    fun submitMsrpQaReviewOfItems(
        @RequestBody request: SubmitMsrpQaReviewOfItemsRequest,
    ): SubmitMsrpQaReviewOfItemsResponse {
        val reviewerToken = sessionDataProvider.getOrThrow().userToken ?: throw unauthorized()
        msrpQaReviewService.submitQaReviewOfItems(reviewerToken, request.msrpReviewItems)
        return SubmitMsrpQaReviewOfItemsResponse()
    }
}
