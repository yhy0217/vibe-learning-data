package com.faire.catalogs.pricing_parity.msrp_appeals.service

import com.faire.api.ApiException.Companion.conflict
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueAppealService
import com.faire.catalogs.pricing_parity.msrp_appeals.jobs.SubmitMsrpAppealJob
import com.faire.catalogs.pricing_parity.msrp_appeals.service.MsrpAppealDecisionResolver.resolveDecision
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.MSRP_BRAND_LEVEL_APPEALS_260921
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpAppealAuditResponse
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates a consolidated MSRP appeal submission and initiates the resulting decision. The senior
 * agent decides every option assigned to the appeal in one payload; the appeal-level decision is
 * derived from those outcomes rather than picked by the agent. Validation is synchronous so it can
 * return a user-facing 400. With brand-level appeals on, the decision is then applied to the brand's
 * open issues in the same request; otherwise a job atomically transitions the remaining APPEALED
 * prices and records the decision.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SubmitMsrpAppealAuditService @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val mispricingIssueAppealService: MispricingIssueAppealService,
) {
    fun submitAppeal(
        appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>,
        outcomesByPriceToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, MsrpAppealProductOptionOutcome>,
        decidedByUserToken: Token<USER>,
        adminComment: String?,
    ): SubmitMsrpAppealAuditResponse {
        // Read against the primary so the assigned set reflects the latest price transitions and is
        // not subject to replica lag.
        val appealUnderReview = transactor.callPrimaryReadOnly { session ->
            val dbAppeal = MsrpViolationAppealQueries.findByTokenOrNull(session, appealToken)
                ?: throw notFound(entityToken = appealToken, message = "MSRP appeal not found")

            if (dbAppeal.decision != null) {
                throw conflict(
                    message = "Appeal already has decision set to ${dbAppeal.decision}",
                    entityToken = appealToken,
                )
            }

            AppealUnderReview(
                brandToken = dbAppeal.brandToken,
                assignedPriceTokens = MispricingResolutionFeedbackIssueQueries
                    .findSelectedForReviewPriceTokensByFeedbackToken(
                        session = session,
                        feedbackToken = dbAppeal.mispricingResolutionFeedbackToken,
                        priceStatuses = ProductUniverseProductOptionPriceStatus.APPEAL_STATUSES +
                            ProductUniverseProductOptionPriceStatus.POST_APPEAL_STATUSES,
                    ),
            )
        }

        val decision = resolveDecision(
            assignedPriceTokens = appealUnderReview.assignedPriceTokens,
            outcomesByPriceToken = outcomesByPriceToken,
            approvalThresholdPct = settings.get(MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT),
        )

        if (settings.get(appealUnderReview.brandToken, MSRP_BRAND_LEVEL_APPEALS_260921)) {
            mispricingIssueAppealService.decideAppealForBrand(
                appealToken = appealToken,
                decision = decision,
                outcomesByPriceToken = outcomesByPriceToken,
                decidedByUserToken = decidedByUserToken,
                adminComment = adminComment,
            )
        } else {
            jobPublisher.publish(
                SubmitMsrpAppealJob(
                    appealToken = appealToken,
                    decision = decision,
                    decidedByUserToken = decidedByUserToken,
                    adminComment = adminComment,
                    optionResolutions = outcomesByPriceToken,
                ),
            )
        }
        return SubmitMsrpAppealAuditResponse()
    }

    private data class AppealUnderReview(
        val brandToken: Token<BRAND>,
        val assignedPriceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    )
}
