package com.faire.catalogs.pricing_parity.msrp_appeals.endpoint

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.toMsrpAppealProductOptionOutcome
import com.faire.catalogs.pricing_parity.msrp_appeals.service.SubmitMsrpAppealAuditService
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.MsrpAdminQueueAccessGuard
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpAppealAuditRequest
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpAppealAuditResponse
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

/**
 * Consolidated MSRP appeal submit endpoint, gated behind the MSRP appeal submit-flow toggle. The
 * senior agent submits an Accept / Reject outcome for every option assigned to the appeal in one
 * call and the backend derives the appeal-level decision.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class SubmitMsrpAppealAuditAction @Inject constructor(
    private val msrpAdminQueueAccessGuard: MsrpAdminQueueAccessGuard,
    private val submitMsrpAppealAuditService: SubmitMsrpAppealAuditService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/catalogs/admin/msrp-reviews/submit-appeal-audit")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    @LogRequest
    fun submitMsrpAppealAudit(
        @RequestBody request: SubmitMsrpAppealAuditRequest,
    ): SubmitMsrpAppealAuditResponse {
        msrpAdminQueueAccessGuard.requireMsrpAppealSubmitFlowEnabled()
        SubmitMsrpAppealAuditRequestValidator.validate(request)

        val appealToken = request.appealToken!!.toToken<MSRP_REVIEW_AUDIT_APPEAL>()
        val outcomesByPriceToken = request.optionResolutions.associate { optionResolution ->
            val priceToken = optionResolution.productUniverseProductOptionPriceToken!!
                .toToken<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
            priceToken to optionResolution.decision.toMsrpAppealProductOptionOutcome()
        }
        val decidedByUserToken = sessionDataProvider.getOrThrow().userToken
            ?: throw unauthorized()

        return submitMsrpAppealAuditService.submitAppeal(
            appealToken = appealToken,
            outcomesByPriceToken = outcomesByPriceToken,
            decidedByUserToken = decidedByUserToken,
            adminComment = request.adminComment,
        )
    }
}
