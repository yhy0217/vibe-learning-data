package com.faire.catalogs.pricing_parity.msrp_review.audit
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils.Companion.INITIAL_NO_MATCH_REASON
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForInitialReview
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForQaReview
import com.faire.catalogs.pricing_parity.msrp_review.submitEscalatedReview
import com.faire.catalogs.pricing_parity.msrp_review.submitInitialReview
import com.faire.catalogs.pricing_parity.msrp_review.submitQaReview
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val ITEM_COUNT = 2

/**
 * A REVIEWS_COMPLETED audit holding a fully reviewed and QA'd item ([fullyReviewedItemToken]) plus an
 * item that was escalated then really de-escalated ([deEscalatedItemToken]), for tests that restart a
 * finished audit. [originalDeEscalatedAt] and [originalDeEscalatedByUserToken] capture the item's
 * de-escalation stamp so tests can assert it is preserved rather than re-applied.
 */
internal data class CompletedReviewAudit(
    val auditToken: Token<MSRP_REVIEW_AUDIT>,
    val fullyReviewedItemToken: Token<MSRP_REVIEW_ITEM>,
    val deEscalatedItemToken: Token<MSRP_REVIEW_ITEM>,
    val originalDeEscalatedAt: DateTime,
    val originalDeEscalatedByUserToken: Token<USER>,
)

/** Builds REVIEWS_COMPLETED audits for restart-flow tests. */
@Singleton
internal class CompletedReviewAuditTestScenarioBuilder @Inject constructor(
    private val support: MsrpReviewTestScenarioUtils,
) {
    fun build(
        initialReviewer: AdminUserTester,
        qaReviewer: AdminUserTester,
        opsReviewer: AdminUserTester,
    ): CompletedReviewAudit {
        val brand = support.createBrand()
        val priceTokens = support.seedReviewRequiredPrices(brand, ITEM_COUNT)
        support.enqueueReviewItems()
        val auditToken = support.findActiveAuditToken(brand)
        val fullyReviewedToken = support.findReviewItemTokenForPrice(priceTokens[0])
        val deEscalatedToken = support.findReviewItemTokenForPrice(priceTokens[1])

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(
            support.priceDecision(fullyReviewedToken),
            support.escalatedInitialDecision(deEscalatedToken),
        )

        opsReviewer.submitEscalatedReview(
            MsrpReviewItem(
                token = deEscalatedToken.id,
                noMatchReason = INITIAL_NO_MATCH_REASON.toNoMatchReason(),
            ),
        )
        val (originalDeEscalatedAt, originalDeEscalatedByUserToken) = support.readDeEscalationStamp(deEscalatedToken)

        support.advanceWithSampling(
            auditToken,
            mapOf(fullyReviewedToken to true, deEscalatedToken to false),
        )

        qaReviewer.claimItemsForQaReview(support.startOfDay())
        qaReviewer.submitQaReview(
            support.priceDecision(fullyReviewedToken).copy(qaReviewComment = "QA verified decision"),
        )

        support.runAdvancement(auditToken)

        return CompletedReviewAudit(
            auditToken = auditToken,
            fullyReviewedItemToken = fullyReviewedToken,
            deEscalatedItemToken = deEscalatedToken,
            originalDeEscalatedAt = originalDeEscalatedAt,
            originalDeEscalatedByUserToken = originalDeEscalatedByUserToken,
        )
    }
}
