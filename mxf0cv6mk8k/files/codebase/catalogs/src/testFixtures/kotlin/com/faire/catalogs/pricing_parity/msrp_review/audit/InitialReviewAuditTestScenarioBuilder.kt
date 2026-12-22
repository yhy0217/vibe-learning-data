package com.faire.catalogs.pricing_parity.msrp_review.audit
import com.faire.brands.BrandEvent
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils.Companion.INITIAL_NO_MATCH_REASON
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForInitialReview
import com.faire.catalogs.pricing_parity.msrp_review.submitEscalatedReview
import com.faire.catalogs.pricing_parity.msrp_review.submitInitialReview
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PENDING_COUNT = 5

private const val ESCALATED_COUNT = 2

private const val COMPLETED_COUNT = 1

private const val MIXED_ITEM_COUNT = PENDING_COUNT + ESCALATED_COUNT + COMPLETED_COUNT

// Comfortably above the default MSRP_REVIEW_BATCH_SIZE (10) so claim tests can exercise both a
// full-batch claim and a same-audit top-up against this audit's unassigned items.
private const val ALL_PENDING_ITEM_COUNT = 14

private const val READY_TO_ADVANCE_ITEM_COUNT = 4

// Each same-createdAt audit holds more than the default MSRP_REVIEW_BATCH_SIZE (10) so a
// single one can fill a full claim batch even when the claim page is split across both
// equally-aged audits.
private const val SAME_CREATED_AT_ITEM_COUNT = 12

private const val BYPASS_PARTIAL_ITEM_COUNT = 3

private const val BYPASS_PARTIAL_SAMPLE_SIZE = 2

private const val BYPASS_FULL_ITEM_COUNT = 2

/**
 * An IN_INITIAL_REVIEW audit and the items within it, categorised by the review state each item is
 * in. Every list defaults to empty, so a given audit shape only populates the categories it holds:
 *
 * - [pendingReviewTokens]: items still awaiting initial review.
 * - [completedReviewTokens]: items whose (non-escalated) initial review is complete.
 * - [escalatedReviewTokens]: items currently escalated.
 * - [deEscalatedReviewTokens]: items escalated during initial review and then de-escalated by ops.
 * - [matchReviewTokens] / [mismatchReviewTokens]: bypass-audit items reviewed to confirm or differ
 *   from the reference price.
 * - [unreviewedReviewTokens]: bypass-audit items that were not sampled for review.
 */
internal data class InitialReviewAudit(
    val brand: BrandEvent,
    val auditToken: Token<MSRP_REVIEW_AUDIT>,
    val pendingReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val completedReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val escalatedReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val deEscalatedReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val matchReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val mismatchReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
    val unreviewedReviewTokens: List<Token<MSRP_REVIEW_ITEM>> = listOf(),
)

/** Builds IN_INITIAL_REVIEW audits in the various shapes MSRP review tests need. */
@Singleton
internal class InitialReviewAuditTestScenarioBuilder @Inject constructor(
    private val support: MsrpReviewTestScenarioUtils,
) {
    /**
     * An audit left untouched after enqueue, holding more than a full claim batch of unassigned,
     * unreviewed items. Used to exercise the claim flow (full-batch soft-lock, same-audit top-up)
     * against freshly enqueued items.
     */
    fun buildAllPending(): InitialReviewAudit {
        val brand = support.createBrand()
        val (auditToken, itemTokens) = seedAndEnqueuePricesForInitialReview(brand, ALL_PENDING_ITEM_COUNT)
        return InitialReviewAudit(
            brand = brand,
            auditToken = auditToken,
            pendingReviewTokens = itemTokens,
        )
    }

    /**
     * An audit holding items still pending initial review, one item whose initial review is
     * complete, and items currently escalated during initial review.
     */
    fun buildInInitialReview(initialReviewer: AdminUserTester): InitialReviewAudit {
        val brand = support.createBrand()
        val (auditToken, itemTokens) = seedAndEnqueuePricesForInitialReview(brand, MIXED_ITEM_COUNT)

        val completedToken = itemTokens.first()
        val escalatedTokens = itemTokens.subList(COMPLETED_COUNT, COMPLETED_COUNT + ESCALATED_COUNT).toList()
        val pendingTokens = itemTokens.subList(COMPLETED_COUNT + ESCALATED_COUNT, itemTokens.size).toList()

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(
            support.noMatchDecision(completedToken),
            support.escalatedInitialDecision(escalatedTokens[0]),
            support.escalatedInitialDecision(escalatedTokens[1]),
        )

        return InitialReviewAudit(
            brand = brand,
            auditToken = auditToken,
            pendingReviewTokens = pendingTokens,
            completedReviewTokens = listOf(completedToken),
            escalatedReviewTokens = escalatedTokens,
        )
    }

    /**
     * An audit with every item initially reviewed and none currently escalated, so advancement can
     * proceed. One item is escalated during initial review and then de-escalated by ops, exercising
     * the de-escalation path without leaving the audit blocked. Not advanced, so a consuming test
     * drives the advancement decision itself.
     */
    fun buildReadyToAdvance(
        initialReviewer: AdminUserTester,
        opsReviewer: AdminUserTester,
    ): InitialReviewAudit {
        val brand = support.createBrand()
        val (auditToken, itemTokens) = seedAndEnqueuePricesForInitialReview(brand, READY_TO_ADVANCE_ITEM_COUNT)
        val deEscalatedToken = itemTokens.first()
        val completedTokens = itemTokens.drop(1)

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(
            support.escalatedInitialDecision(deEscalatedToken),
            *completedTokens.map { support.noMatchDecision(it) }.toTypedArray(),
        )
        opsReviewer.submitEscalatedReview(
            MsrpReviewItem(
                token = deEscalatedToken.id,
                noMatchReason = INITIAL_NO_MATCH_REASON.toNoMatchReason(),
            ),
        )

        return InitialReviewAudit(
            brand = brand,
            auditToken = auditToken,
            completedReviewTokens = completedTokens,
            deEscalatedReviewTokens = listOf(deEscalatedToken),
        )
    }

    /**
     * An audit with every non-escalated item initially reviewed but one item still escalated, so
     * advancement is blocked on the escalation rather than on any pending review. Not advanced.
     */
    fun buildAdvancementBlockedByEscalation(initialReviewer: AdminUserTester): InitialReviewAudit {
        val brand = support.createBrand()
        val (auditToken, itemTokens) = seedAndEnqueuePricesForInitialReview(brand, READY_TO_ADVANCE_ITEM_COUNT)
        val escalatedToken = itemTokens.first()
        val completedTokens = itemTokens.drop(1)

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(
            support.escalatedInitialDecision(escalatedToken),
            *completedTokens.map { support.noMatchDecision(it) }.toTypedArray(),
        )

        return InitialReviewAudit(
            brand = brand,
            auditToken = auditToken,
            completedReviewTokens = completedTokens,
            escalatedReviewTokens = listOf(escalatedToken),
        )
    }

    /**
     * An audit built under the review bypass, holding three items of which only two are sampled for
     * review and reviewed (one match, one mismatch), leaving one unsampled, unreviewed item. The
     * initial-review sample size is narrowed to two for this audit's enqueue so the sampler marks
     * exactly two items review-required. Not advanced.
     */
    fun buildBypassPartialSample(initialReviewer: AdminUserTester): InitialReviewAudit {
        val brand = support.createBrand()
        val priceTokens = support.withInitialReviewSampleSize(BYPASS_PARTIAL_SAMPLE_SIZE) {
            val seeded = support.seedReviewRequiredPrices(brand, BYPASS_PARTIAL_ITEM_COUNT)
            support.enqueueReviewItems()
            seeded
        }
        val auditToken = support.findActiveAuditToken(brand)
        val itemTokens = priceTokens.map { support.findReviewItemTokenForPrice(it) }
        val requiredTokens = support.findRequiredReviewItemTokens(auditToken)
        val matchToken = requiredTokens[0]
        val mismatchToken = requiredTokens[1]
        val unreviewedToken = (itemTokens - requiredTokens.toSet()).single()

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(
            support.priceDecision(matchToken),
            support.mismatchPriceDecision(mismatchToken),
        )

        return InitialReviewAudit(
            brand = brand,
            auditToken = auditToken,
            matchReviewTokens = listOf(matchToken),
            mismatchReviewTokens = listOf(mismatchToken),
            unreviewedReviewTokens = listOf(unreviewedToken),
        )
    }

    /**
     * An audit built under the review bypass whose entire item set is sampled for review and reviewed
     * (one match, one mismatch), so the reviewed sample equals the audit's total item count. Not
     * advanced.
     */
    fun buildBypassFullSample(initialReviewer: AdminUserTester): InitialReviewAudit {
        val brand = support.createBrand()
        val (auditToken, itemTokens) = seedAndEnqueuePricesForInitialReview(brand, BYPASS_FULL_ITEM_COUNT)
        val matchToken = itemTokens[0]
        val mismatchToken = itemTokens[1]

        initialReviewer.claimItemsForInitialReview(support.startOfDay())
        initialReviewer.submitInitialReview(
            support.priceDecision(matchToken),
            support.mismatchPriceDecision(mismatchToken),
        )

        return InitialReviewAudit(
            brand = brand,
            auditToken = auditToken,
            matchReviewTokens = listOf(matchToken),
            mismatchReviewTokens = listOf(mismatchToken),
        )
    }

    /**
     * Two IN_INITIAL_REVIEW audits that share a createdAt by seeding both brands' prices before
     * running a single enqueue tick, so both audits (and their items) are written in the same
     * transaction at the same instant, mirroring a production tick that enqueues multiple brands at
     * once. Each audit holds a batch's worth of unassigned, unreviewed items so a single audit can
     * fill a full claim batch even when the claim page is split across both equally-aged audits.
     */
    fun buildSameCreatedAtAudits(): List<InitialReviewAudit> {
        val brandFirst = support.createBrand()
        val brandSecond = support.createBrand()
        val priceTokensByBrand = linkedMapOf(
            brandFirst to support.seedReviewRequiredPrices(brandFirst, SAME_CREATED_AT_ITEM_COUNT),
            brandSecond to support.seedReviewRequiredPrices(brandSecond, SAME_CREATED_AT_ITEM_COUNT),
        )
        support.enqueueReviewItems()
        return priceTokensByBrand.map { (brand, priceTokens) ->
            InitialReviewAudit(
                brand = brand,
                auditToken = support.findActiveAuditToken(brand),
                pendingReviewTokens = priceTokens.map { support.findReviewItemTokenForPrice(it) },
            )
        }
    }

    private fun seedAndEnqueuePricesForInitialReview(
        brand: BrandEvent,
        count: Int,
    ): Pair<Token<MSRP_REVIEW_AUDIT>, List<Token<MSRP_REVIEW_ITEM>>> {
        val priceTokens = support.seedReviewRequiredPrices(brand, count)
        support.enqueueReviewItems()
        val auditToken = support.findActiveAuditToken(brand)
        return auditToken to priceTokens.map { support.findReviewItemTokenForPrice(it) }
    }
}
