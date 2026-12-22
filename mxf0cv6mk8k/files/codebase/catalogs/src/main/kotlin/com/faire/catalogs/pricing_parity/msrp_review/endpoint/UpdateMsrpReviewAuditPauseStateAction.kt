package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewAuditPauseStateWriter
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.UpdateMsrpReviewAuditPauseStateRequest
import com.faire.proto.pricing_parity.msrp_review.UpdateMsrpReviewAuditPauseStateResponse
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
internal class UpdateMsrpReviewAuditPauseStateAction @Inject constructor(
    private val msrpReviewAuditPauseStateWriter: MsrpReviewAuditPauseStateWriter,
) : WebAction {
    @Post("/api/catalogs/admin/msrp-reviews/update-audit-pause-state")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    @LogRequest
    fun updateMsrpReviewAuditPauseState(
        @RequestBody request: UpdateMsrpReviewAuditPauseStateRequest,
    ): UpdateMsrpReviewAuditPauseStateResponse {
        val auditToken = request.auditToken?.takeIf { it.isNotBlank() }?.toToken<MSRP_REVIEW_AUDIT>()
            ?: throw badRequest("auditToken is required")
        val shouldPause = request.shouldPause ?: throw badRequest("shouldPause is required")
        msrpReviewAuditPauseStateWriter.updatePauseState(auditToken, shouldPause)
        return UpdateMsrpReviewAuditPauseStateResponse()
    }
}
