package com.faire.catalogs.pricing_parity.msrp_review.audit
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils.Companion.INITIAL_NO_MATCH_REASON
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForInitialReview
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForQaReview
import com.faire.catalogs.pricing_parity.msrp_review.submitInitialReview
import com.faire.catalogs.pricing_parity.msrp_review.submitQaReview
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PENDING_QA_ITEM_COUNT = 6

private const val ALL_QA_ITEM_COUNT = 2

/**
 * An IN_SECONDARY_REVIEW audit and the items within it, categorised by decision shape and QA state.
 * Every list defaults to empty, so a given audit shape only populates the categories it holds:
 *
 * - [noMatchReviewTokens] / [noPriceReviewTokens] / [priceAndCaseSizeReviewTokens]: QA-pending items
 *   in each of the three decision shapes.
 * - [notRequiringQaReviewTokens]: an initial-reviewed item not sampled into QA.
 * - [completedQaReviewTokens]: items whose QA review is complete.
 * - [escalatedReviewTokens]: items currently escalated.
 */
internal data class SecondaryReviewAudit(
    val auditToken: Token<MSRP_REVIEW_AUDIT>,
    val noMatchReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val noPriceReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val priceAndCaseSizeReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val notRequiringQaReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val completedQaReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val escalatedReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
)

/** Builds IN_SECONDARY_REVIEW audits in the various shapes MSRP review tests need. */
@Singleton
internal class SecondaryReviewAuditTestScenarioBuilder @Inject constructor(
    private val support: MsrpReviewTestScenarioUtils,
) {
    /**
     * An audit holding claimable QA-required items in the three decision shapes (all assigned to
     * [qaReviewer]), an initial-reviewed item not sampled into QA, an item another reviewer already
     * QA'd, and an item QA'd then escalated. Only `hasEscalatedItems` is set on the audit; the
     * per-item flow never marks the whole audit escalated.
     */
    fun buildWithPendingQa(
        initialReviewer: AdminUserTester,
        qaReviewer: AdminUserTester,
    ): SecondaryReviewAudit {
        val brand = support.createBrand()
        val priceTokens = support.seedReviewRequiredPrices(brand, PENDING_QA_ITEM_COUNT)
        support.enqueueReviewItems()
        val auditToken = support.findActiveAuditToken(brand)
        val itemTokens = priceTokens.map { support.findReviewItemTokenForPrice(it) }
        val (noMatchToken, noPriceToken, priceToken) = itemTokens
        val notRequiringQaToken = itemTokens[3]
        val completedQaToken = itemTokens[4]
        val escalatedToken = itemTokens[5]

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(
            support.noMatchDecision(noMatchToken),
            support.noPriceDecision(noPriceToken),
            support.priceDecision(priceToken),
            support.noMatchDecision(notRequiringQaToken),
            support.noMatchDecision(completedQaToken),
            support.noMatchDecision(escalatedToken),
        )

        // Sample every item into QA except the one that must stay initial-reviewed-only.
        support.advanceWithSampling(
            auditToken,
            mapOf(
                noMatchToken to true,
                noPriceToken to true,
                priceToken to true,
                completedQaToken to true,
                escalatedToken to true,
                notRequiringQaToken to false,
            ),
        )

        qaReviewer.claimItemsForQaReview(support.startOfDay())
        qaReviewer.submitQaReview(
            support.noMatchDecision(completedQaToken).copy(qaReviewComment = "QA verified decision"),
            MsrpReviewItem(
                token = escalatedToken.id,
                noMatchReason = INITIAL_NO_MATCH_REASON.toNoMatchReason(),
                isEscalated = true,
                qaReviewComment = "QA escalating for senior review",
            ),
        )

        return SecondaryReviewAudit(
            auditToken = auditToken,
            noMatchReviewTokens = listOf(noMatchToken),
            noPriceReviewTokens = listOf(noPriceToken),
            priceAndCaseSizeReviewTokens = listOf(priceToken),
            notRequiringQaReviewTokens = listOf(notRequiringQaToken),
            completedQaReviewTokens = listOf(completedQaToken),
            escalatedReviewTokens = listOf(escalatedToken),
        )
    }

    /**
     * An audit with every QA-required item QA-reviewed, so it is poised to advance to
     * reviews-completed without having been advanced. When [escalateOneAtQa] is true one item is
     * escalated during QA, blocking advancement; otherwise nothing blocks it. Not advanced, so a
     * consuming test drives the advancement decision itself.
     */
    fun buildAllQaCompleted(
        initialReviewer: AdminUserTester,
        qaReviewer: AdminUserTester,
        escalateOneAtQa: Boolean,
    ): SecondaryReviewAudit {
        val brand = support.createBrand()
        val priceTokens = support.seedReviewRequiredPrices(brand, ALL_QA_ITEM_COUNT)
        support.enqueueReviewItems()
        val auditToken = support.findActiveAuditToken(brand)
        val itemTokens = priceTokens.map { support.findReviewItemTokenForPrice(it) }

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(*itemTokens.map { support.noMatchDecision(it) }.toTypedArray())

        // Sample every item into QA so QA review can be completed for the whole audit.
        support.advanceWithSampling(auditToken, itemTokens.associateWith { true })

        qaReviewer.claimItemsForQaReview(support.startOfDay())
        val escalatedToken = itemTokens.last().takeIf { escalateOneAtQa }
        val qaDecisions = itemTokens.map { itemToken ->
            if (itemToken == escalatedToken) {
                MsrpReviewItem(
                    token = itemToken.id,
                    noMatchReason = INITIAL_NO_MATCH_REASON.toNoMatchReason(),
                    isEscalated = true,
                    qaReviewComment = "QA escalating for senior review",
                )
            } else {
                support.noMatchDecision(itemToken).copy(qaReviewComment = "QA verified decision")
            }
        }
        qaReviewer.submitQaReview(*qaDecisions.toTypedArray())

        return SecondaryReviewAudit(
            auditToken = auditToken,
            completedQaReviewTokens = itemTokens,
            escalatedReviewTokens = listOfNotNull(escalatedToken),
        )
    }
}
