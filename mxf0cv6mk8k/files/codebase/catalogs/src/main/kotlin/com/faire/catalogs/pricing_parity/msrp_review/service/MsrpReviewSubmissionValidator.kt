package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.toCurrencyUnit
import com.faire.persistence.ReadSession
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem

/**
 * Validates an MSRP review submission so a rejected request never records a partial result. Item
 * payload completeness is shared across review stages, while submittability is checked per stage
 * because each stage reads different review fields and has its own preconditions.
 *
 * Every validation rejects the whole request with a 400 on the first violation.
 */
internal object MsrpReviewSubmissionValidator {
    private const val SELLER_NAME_MAX_LENGTH = 255

    private fun hasAnyDecisionField(reviewItem: MsrpReviewItem): Boolean {
        return hasNoMatchReviewReason(reviewItem) || hasNoPriceReviewReason(reviewItem) ||
            reviewItem.observedPrice != null || reviewItem.observedCaseSize != null
    }

    /**
     * True when the payload carries any field that a review-decision write would persist or
     * overwrite. Brand Match and Seller Name are included so ops-edit routing never treats a
     * payload carrying only those fields as comment-only; that path resets the item and would
     * silently drop the answers. Completeness still requires a no-match / no-price /
     * price+case-size decision — Brand Match or Seller Name alone is not one.
     */
    internal fun hasAnyOpsReviewField(reviewItem: MsrpReviewItem): Boolean =
        hasAnyDecisionField(reviewItem) || hasBrandMatchOutcome(reviewItem) || hasSellerName(reviewItem)

    private fun validateReviewItemToken(reviewItem: MsrpReviewItem): String =
        requireRequestNotNull(reviewItem.token) { "MSRP review item token is required" }

    /**
     * Validates a single item's decision shape: exactly one of no-match reason, no-price reason, or
     * both price-and-case-size must be present. Any price or case-size field present must form a
     * complete pair. `*_UNKNOWN` enum values are treated as unset.
     */
    private fun validateReviewCompleted(reviewItem: MsrpReviewItem) {
        val tokenStr = validateReviewItemToken(reviewItem)

        val hasPriceOrCaseSize = reviewItem.observedPrice != null || reviewItem.observedCaseSize != null
        val hasPriceAndCaseSize =
            reviewItem.observedPrice?.amountCents != null &&
                reviewItem.observedPrice?.currency?.toCurrencyUnit() != null &&
                reviewItem.observedCaseSize != null

        requireRequest(!hasPriceOrCaseSize || hasPriceAndCaseSize) {
            "MSRP review item $tokenStr has incomplete fields: both a price amount with a " +
                "valid currency and a case size are required."
        }

        // hasNoMatchReason, hasNoPriceReason, or hasPriceAndCaseSize are mutually exclusive outcomes
        // so only one outcome can be true. Note: `xor` is not used here because it produces true when
        // all outcomes are true which is not the desired behavior.
        requireRequest(
            listOf(hasNoMatchReviewReason(reviewItem), hasNoPriceReviewReason(reviewItem), hasPriceAndCaseSize)
                .count { it } == 1,
        ) {
            "MSRP review item $tokenStr must have exactly one of the following: " +
                "no match reason, no price reason, or both price and case size."
        }
    }

    /**
     * Applies independently toggled Amazon-sourced requirements against a single source-token
     * lookup. Brand Match is required when [requireBrandMatchOutcome] is true; a non-blank Seller
     * Name is required when [requireSellerName] is true. Neither requirement depends on the other
     * flag. An item is Amazon-sourced IFF any of its option price rows has source AMAZON. When
     * [exemptEscalatedItems] is true, items submitted as escalated are skipped because their
     * decision is not final.
     *
     * [amazonSourceContext] is read lazily and only after the early-return guard below, so that with
     * both requirement settings off (the production default) the Amazon-source queries never run.
     * Callers that also need the Amazon-source context for other purposes (e.g. QA-hold routing)
     * should share the same [Lazy] instance so it is computed at most once per submission.
     */
    fun validateAmazonSourcedItemRequirements(
        reviewItems: List<MsrpReviewItem>,
        reviewItemTokens: List<Token<MSRP_REVIEW_ITEM>>,
        requireBrandMatchOutcome: Boolean,
        requireSellerName: Boolean,
        exemptEscalatedItems: Boolean,
        amazonSourceContext: Lazy<MsrpReviewItemAmazonSourceResolver.AmazonSourceContext>,
    ) {
        if ((!requireBrandMatchOutcome && !requireSellerName) || reviewItemTokens.isEmpty()) return

        val amazonSourcedTokens = amazonSourceContext.value.amazonSourcedItemTokens()
        for ((reviewItem, token) in reviewItems.zip(reviewItemTokens)) {
            if (exemptEscalatedItems && reviewItem.isEscalated == true) continue
            if (token !in amazonSourcedTokens) continue
            if (requireBrandMatchOutcome) {
                requireRequest(hasBrandMatchOutcome(reviewItem)) {
                    "MSRP review item $token is Amazon-sourced and requires a Brand Match answer."
                }
            }
            if (requireSellerName) {
                requireRequest(!reviewItem.sellerName.isNullOrBlank()) {
                    "MSRP review item $token is Amazon-sourced and requires a non-blank Seller Name."
                }
            }
        }
    }

    /**
     * Validates that a single item carries at most one review outcome, without requiring it to be
     * complete. Used for escalated items, which may be left unfinished but must never record two
     * conflicting decisions. A no-match reason, a no-price reason, and any observed price or case
     * size are each treated as a distinct outcome; `*_UNKNOWN` enum values are treated as unset.
     */
    private fun validateNoConflictingReviewOutcomes(reviewItem: MsrpReviewItem) {
        val tokenStr = validateReviewItemToken(reviewItem)

        val hasPriceOrCaseSize = reviewItem.observedPrice != null || reviewItem.observedCaseSize != null

        requireRequest(
            listOf(hasNoMatchReviewReason(reviewItem), hasNoPriceReviewReason(reviewItem), hasPriceOrCaseSize)
                .count { it } <= 1,
        ) {
            "MSRP review item $tokenStr has conflicting outcomes: at most one of a no match reason, " +
                "a no price reason, or a price or case size may be present."
        }
    }

    private fun hasNoMatchReviewReason(reviewItem: MsrpReviewItem): Boolean =
        reviewItem.noMatchReason != null &&
            reviewItem.noMatchReason != MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_UNKNOWN

    private fun hasNoPriceReviewReason(reviewItem: MsrpReviewItem): Boolean =
        reviewItem.noPriceReason != null &&
            reviewItem.noPriceReason != MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_UNKNOWN

    private fun hasBrandMatchOutcome(reviewItem: MsrpReviewItem): Boolean =
        reviewItem.brandMatchOutcome != null &&
            reviewItem.brandMatchOutcome != MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN

    private fun hasSellerName(reviewItem: MsrpReviewItem): Boolean =
        !reviewItem.sellerName.isNullOrBlank()

    private fun validateSellerNameLength(reviewItem: MsrpReviewItem) {
        val sellerName = reviewItem.sellerName ?: return
        requireRequest(sellerName.length <= SELLER_NAME_MAX_LENGTH) {
            "sellerName must not exceed $SELLER_NAME_MAX_LENGTH characters"
        }
    }

    /**
     * Validates each submitted item's payload for the initial-review flow. Every item must carry a
     * non-null token. Each non-escalated item must carry exactly one decision: a no-match reason, a
     * no-price reason, or both a price amount with a valid currency and a case size. An escalated
     * item need not be complete, but must still not record more than one conflicting outcome and must
     * carry a non-blank initial reviewer comment explaining why it was escalated. `*_UNKNOWN` enum
     * values are treated as unset.
     */
    fun validateInitialReviewBatchCompleted(reviewItems: List<MsrpReviewItem>) {
        for (reviewItem in reviewItems) {
            val tokenStr = validateReviewItemToken(reviewItem)
            validateSellerNameLength(reviewItem)
            if (reviewItem.isEscalated != true) {
                validateReviewCompleted(reviewItem)
            } else {
                validateNoConflictingReviewOutcomes(reviewItem)
                requireRequest(!reviewItem.initialReviewComment.isNullOrBlank()) {
                    "Escalated MSRP review item $tokenStr requires a non-blank initial reviewer comment."
                }
            }
        }
    }

    /**
     * Validates each submitted item's payload for the QA-review flow. Every item must carry a
     * non-null token. Each non-escalated item must carry exactly one decision: a no-match reason, a
     * no-price reason, or both a price amount with a valid currency and a case size. An escalated
     * item need not be complete, but must still not record more than one conflicting outcome and must
     * carry a non-blank QA reviewer comment explaining why it was escalated. `*_UNKNOWN` enum values
     * are treated as unset.
     */
    fun validateQaReviewBatchCompleted(reviewItems: List<MsrpReviewItem>) {
        for (reviewItem in reviewItems) {
            val tokenStr = validateReviewItemToken(reviewItem)
            validateSellerNameLength(reviewItem)
            if (reviewItem.isEscalated != true) {
                validateReviewCompleted(reviewItem)
            } else {
                validateNoConflictingReviewOutcomes(reviewItem)
                requireRequest(!reviewItem.qaReviewComment.isNullOrBlank()) {
                    "Escalated MSRP review item $tokenStr requires a non-blank QA reviewer comment."
                }
            }
        }
    }

    /**
     * Validates each submitted item's payload for the ops-edit flow. Every item must carry a non-null
     * token. Items with any ops review field (a decision field, a Brand Match outcome, or a Seller
     * Name) must form a complete decision; items with none must include a non-blank opsComment. The
     * DB-state-dependent rule (non-escalated comment-only -> 400) is enforced by the service because
     * it requires the loaded DB row.
     */
    fun validateReviewOpsEditBatchCompleted(reviewItems: List<MsrpReviewItem>) {
        for (reviewItem in reviewItems) {
            val tokenStr = validateReviewItemToken(reviewItem)
            validateSellerNameLength(reviewItem)
            if (hasAnyOpsReviewField(reviewItem)) {
                validateReviewCompleted(reviewItem)
            } else {
                requireRequest(!reviewItem.opsComment.isNullOrBlank()) {
                    "MSRP review item $tokenStr has no review fields; a non-blank opsComment is required."
                }
            }
        }
    }

    /**
     * Rejects a submission that references the same review item more than once, so two conflicting
     * decisions for one item can never be recorded in a single request.
     *
     * Uniqueness is checked on the canonical [Token] rather than the raw request string: token
     * construction strips any owned-token signature suffix, so two strings that differ only by that
     * suffix address the same DB row and must be treated as duplicates here.
     */
    fun validateReviewItemsAreUnique(reviewItems: List<MsrpReviewItem>) {
        val seenTokens = mutableSetOf<Token<MSRP_REVIEW_ITEM>>()
        for (reviewItem in reviewItems) {
            val tokenStr = validateReviewItemToken(reviewItem)
            requireRequest(seenTokens.add(tokenStr.toValidatedToken<MSRP_REVIEW_ITEM>())) {
                "MSRP review item $tokenStr is duplicated in the submission"
            }
        }
    }

    private fun validateReviewItemsBelongToSameAudit(
        session: ReadSession,
        dbReviewItems: Collection<DbMsrpReviewItem>,
    ) {
        requireRequest(dbReviewItems.mapTo(mutableSetOf()) { it.auditToken }.size <= 1) {
            "All submitted review items must belong to the same audit"
        }
    }

    /**
     * Confirms each submitted item can be initial-reviewed by [reviewerToken]: it must exist, not
     * already be reviewed, be assigned to this reviewer, and not currently be escalated. All items
     * must also belong to the same audit. [dbReviewItemsByToken] holds the items already loaded by
     * the caller, keyed by token.
     */
    fun validateInitialReviewItemsAreSubmittable(
        session: ReadSession,
        reviewItemTokens: List<Token<MSRP_REVIEW_ITEM>>,
        dbReviewItemsByToken: Map<Token<MSRP_REVIEW_ITEM>, DbMsrpReviewItem>,
        reviewerToken: Token<USER>,
    ) {
        validateReviewItemsBelongToSameAudit(session, dbReviewItemsByToken.values)
        for (token in reviewItemTokens) {
            val dbReviewItem = requireRequestNotNull(dbReviewItemsByToken[token]) {
                "MSRP review item $token was not found"
            }
            requireRequest(dbReviewItem.initialReviewCompletedAt == null) {
                "MSRP review item $token has already been submitted"
            }
            requireRequest(dbReviewItem.initialReviewerToken == reviewerToken) {
                "MSRP review item $token is not assigned to this reviewer"
            }
            requireRequest(!dbReviewItem.isCurrentlyEscalated()) {
                "MSRP review item $token has already been escalated"
            }
        }
    }

    /**
     * Confirms each submitted item can be QA-reviewed by [reviewerToken]: it must exist, require QA
     * review, not already be QA-reviewed, be assigned to this reviewer, and not currently be
     * escalated. All items must also belong to the same audit. [dbReviewItemsByToken] holds the items
     * already loaded by the caller, keyed by token.
     */
    fun validateQaReviewItemsAreSubmittable(
        session: ReadSession,
        reviewItemTokens: List<Token<MSRP_REVIEW_ITEM>>,
        dbReviewItemsByToken: Map<Token<MSRP_REVIEW_ITEM>, DbMsrpReviewItem>,
        reviewerToken: Token<USER>,
    ) {
        validateReviewItemsBelongToSameAudit(session, dbReviewItemsByToken.values)
        for (token in reviewItemTokens) {
            val dbReviewItem = requireRequestNotNull(dbReviewItemsByToken[token]) {
                "MSRP review item $token was not found"
            }
            requireRequest(dbReviewItem.qaReviewRequired) {
                "MSRP review item $token does not require QA review"
            }
            requireRequest(dbReviewItem.qaReviewCompletedAt == null) {
                "MSRP review item $token has already been QA reviewed"
            }
            requireRequest(dbReviewItem.qaReviewerToken == reviewerToken) {
                "MSRP review item $token is not assigned to this QA reviewer"
            }
            requireRequest(!dbReviewItem.isCurrentlyEscalated()) {
                "MSRP review item $token is currently escalated"
            }
        }
    }

    /**
     * Confirms each submitted item token resolves to a loaded DB item, and that all items belong to
     * the same audit. The single-audit constraint guarantees the service only needs to publish one
     * advancement job. Escalation state and other per-stage constraints are checked by the service
     * via the resolver.
     */
    fun validateReviewEditItemsAreSubmittable(
        session: ReadSession,
        reviewItemTokens: List<Token<MSRP_REVIEW_ITEM>>,
        dbReviewItemsByToken: Map<Token<MSRP_REVIEW_ITEM>, DbMsrpReviewItem>,
    ) {
        val dbReviewItems = reviewItemTokens.map { token ->
            requireRequestNotNull(dbReviewItemsByToken[token]) {
                "MSRP review item $token was not found"
            }
        }
        validateReviewItemsBelongToSameAudit(session, dbReviewItems)
    }
}
