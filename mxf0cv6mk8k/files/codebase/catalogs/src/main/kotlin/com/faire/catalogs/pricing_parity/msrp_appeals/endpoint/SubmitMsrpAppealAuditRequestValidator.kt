package com.faire.catalogs.pricing_parity.msrp_appeals.endpoint

import com.faire.api.requireRequest
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealProductOptionDecisionEnum.MsrpAppealProductOptionDecision
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpAppealAuditRequest

/**
 * Validates the shape of a [SubmitMsrpAppealAuditRequest] at the API boundary. Whether the
 * submitted outcomes actually cover the options assigned to the appeal needs database state and is
 * checked in the service layer. Rejects with 400 on the first violation found.
 */
internal object SubmitMsrpAppealAuditRequestValidator {

    private const val MAX_ADMIN_COMMENT_LENGTH = 500
    private const val MAX_OPTION_RESOLUTIONS = 500

    fun validate(request: SubmitMsrpAppealAuditRequest) {
        requireRequest(!request.appealToken.isNullOrBlank()) { "appealToken is required" }
        requireRequest(request.optionResolutions.size <= MAX_OPTION_RESOLUTIONS) {
            "at most $MAX_OPTION_RESOLUTIONS option resolutions are allowed"
        }
        for (optionResolution in request.optionResolutions) {
            requireRequest(!optionResolution.productUniverseProductOptionPriceToken.isNullOrBlank()) {
                "productUniverseProductOptionPriceToken is required on every option resolution"
            }
            requireRequest(
                optionResolution.decision ==
                    MsrpAppealProductOptionDecision.MSRP_APPEAL_PRODUCT_OPTION_DECISION_ACCEPTED ||
                    optionResolution.decision ==
                    MsrpAppealProductOptionDecision.MSRP_APPEAL_PRODUCT_OPTION_DECISION_REJECTED,
            ) { "decision must be ACCEPTED or REJECTED on every option resolution" }
        }
        val priceTokens = request.optionResolutions.map { it.productUniverseProductOptionPriceToken }
        requireRequest(priceTokens.size == priceTokens.toSet().size) {
            "option resolutions must not repeat a productUniverseProductOptionPriceToken"
        }
        val adminComment = request.adminComment
        requireRequest(adminComment == null || adminComment.length <= MAX_ADMIN_COMMENT_LENGTH) {
            "adminComment must not exceed $MAX_ADMIN_COMMENT_LENGTH characters"
        }
    }
}
