package com.faire.catalogs.pricing_parity.msrp_review.audit
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForInitialReview
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForQaReview
import com.faire.catalogs.pricing_parity.msrp_review.submitInitialReview
import com.faire.catalogs.pricing_parity.msrp_review.submitQaReview
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val ITEM_COUNT = 1

/** A READY_FOR_BRAND audit, written back and handed off, for advancement no-op tests. */
internal data class ReadyForBrandReviewAudit(
    val auditToken: Token<MSRP_REVIEW_AUDIT>,
)

/** Builds terminal READY_FOR_BRAND audits. */
@Singleton
internal class ReadyForBrandAuditTestScenarioBuilder @Inject constructor(
    private val support: MsrpReviewTestScenarioUtils,
) {
    /**
     * A single item is fully reviewed and QA'd, the audit is advanced to reviews-completed, then the
     * writeback job hands it off to the brand (terminal state).
     */
    fun build(
        initialReviewer: AdminUserTester,
        qaReviewer: AdminUserTester,
    ): ReadyForBrandReviewAudit {
        val brand = support.createBrand()
        val priceTokens = support.seedReviewRequiredPrices(brand, ITEM_COUNT)
        support.enqueueReviewItems()
        val auditToken = support.findActiveAuditToken(brand)
        val itemToken = support.findReviewItemTokenForPrice(priceTokens.single())

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(support.priceDecision(itemToken))

        support.advanceWithSampling(auditToken, mapOf(itemToken to true))

        qaReviewer.claimItemsForQaReview(support.startOfDay())
        qaReviewer.submitQaReview(support.priceDecision(itemToken).copy(qaReviewComment = "QA verified decision"))

        support.runAdvancement(auditToken)
        support.runOutput(auditToken)

        return ReadyForBrandReviewAudit(auditToken = auditToken)
    }
}
