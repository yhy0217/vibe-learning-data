package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.FaireMoney

/**
 * What [MsrpReviewPriceAuditAssigner] decided to do with one candidate price. The writer
 * consumes a list of these and performs every DB mutation in one pass.
 */
internal data class MsrpReviewPriceAssignment(
    val candidate: MsrpReviewCandidatePrice,
    val reviewItem: ReviewItemAssignment,
)

/**
 * Two product options collapse into the same review entry when they share product, Faire-side
 * retail price, and reference MSRP. Grouping these near-duplicate prices into a single entry
 * lets one reviewer decision cover them all rather than evaluating each option separately.
 */
internal data class ProductOptionPriceGroupingKey(
    val productToken: Token<PRODUCT>,
    val faireRetailPrice: FaireMoney?,
    val referenceMsrp: FaireMoney,
)

/** Per-candidate placement decision. */
internal sealed class ReviewItemAssignment {
    /** Re-point an existing item-option row at the candidate's fresher price. */
    internal data class ReplacePriceInExistingReviewOption(
        val token: Token<MSRP_REVIEW_ITEM>,
    ) : ReviewItemAssignment()

    /** Add the candidate to an existing review item as a new option-row. */
    internal data class AttachPriceAsNewOptionToExistingReview(
        val token: Token<MSRP_REVIEW_ITEM>,
    ) : ReviewItemAssignment()

    /**
     * Open a new review item under an audit that already exists. Two assignments with the same
     * `(auditToken, productOptionGroupingKey)` are equal so the writer can de-duplicate via
     * value equality and create one DB row between them.
     */
    internal data class NewReviewInExistingAudit(
        val auditToken: Token<MSRP_REVIEW_AUDIT>,
        val productOptionGroupingKey: ProductOptionPriceGroupingKey,
    ) : ReviewItemAssignment()

    /**
     * Mint a new audit for [brandToken] and open a new review item under it. Two assignments
     * with the same `(brandToken, productOptionGroupingKey)` are equal so the writer can
     * de-duplicate via value equality and create one DB row between them; the writer also
     * groups by [brandToken] so all of a brand's instances share the one minted audit.
     */
    internal data class NewReviewInNewAudit(
        val brandToken: Token<BRAND>,
        val productOptionGroupingKey: ProductOptionPriceGroupingKey,
    ) : ReviewItemAssignment()

    /**
     * The candidate is not enqueued for review; the writer invalidates its price row. Used
     * when the brand's audit has already moved past the initial-review stage, so adding the
     * candidate to it would either disturb a completed review or is simply not allowed, and
     * the brand is not eligible for a new audit either.
     */
    internal data object None : ReviewItemAssignment()
}
