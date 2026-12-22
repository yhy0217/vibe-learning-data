package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Applies the placement decisions produced by [MsrpReviewPriceAuditAssigner]. Every DB mutation
 * for one enqueue tick happens here, in a single primary write transaction provided by the
 * caller.
 *
 * The work is performed in five passes over the assignment list so that audits, items, and
 * option-rows are created in dependency order, replacements re-point existing rows after the
 * inserts, and the various invalidations are collected into a single bulk call at the end.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewPriceAssignmentWriter @Inject internal constructor(
    private val auditFactory: DbMsrpReviewAudit.Factory,
    private val reviewItemFactory: DbMsrpReviewItem.Factory,
    private val reviewItemProductOptionFactory: DbMsrpReviewItemProductOption.Factory,
    private val msrpReviewPriceInvalidator: MsrpReviewPriceInvalidator,
) {
    fun addPriceAssignmentsToReviewQueue(
        session: WriteSession,
        assignments: List<MsrpReviewPriceAssignment>,
    ) {
        if (assignments.isEmpty()) return
        val createdAuditTokenByBrand = createNewAuditsByBrand(session, assignments)
        val createdReviewByToken = createNewReviewItems(session, assignments, createdAuditTokenByBrand)
        insertReviewItemOptionRows(session, assignments, createdReviewByToken)
        val displacedPriceTokens = applyPriceReplacements(session, assignments)
        invalidateUnassignedAndDisplacedPrices(session, assignments, displacedPriceTokens)
        markQueuedPricesSelectedForReview(session, assignments)
    }

    /**
     * Stamp `reviewStatus = INITIAL_REVIEW_SELECTED` on every candidate price that was queued onto
     * a review this tick (a new option-row insert or a re-point's fresher price). The unqueued-price
     * fetcher keys off `reviewStatus IS NULL`, so without this the queued rows — which stay
     * `REVIEW_REQUIRED` until reviewed — would be re-fetched and re-processed on the next tick.
     */
    private fun markQueuedPricesSelectedForReview(
        session: WriteSession,
        assignments: List<MsrpReviewPriceAssignment>,
    ) {
        val queuedPriceTokens = assignments
            .filterNot { it.reviewItem is ReviewItemAssignment.None }
            .mapToSet { it.candidate.priceToken }
        if (queuedPriceTokens.isEmpty()) return
        val dbPriceRows = ProductUniverseProductOptionPriceQueries.findReviewRequiredPricesByTokens(
            session = session,
            priceTokens = queuedPriceTokens,
        )
        for (dbPriceRow in dbPriceRows) {
            dbPriceRow.setReviewStatus(session, ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_SELECTED)
        }
    }

    /**
     * Create one new audit per brand whose assignments need one. Keyed by `brandToken` rather
     * than by assignment instance because every same-brand [ReviewItemAssignment.NewReviewInNewAudit]
     * is intended to land in the same minted audit.
     */
    private fun createNewAuditsByBrand(
        session: WriteSession,
        assignments: List<MsrpReviewPriceAssignment>,
    ): Map<Token<BRAND>, Token<MSRP_REVIEW_AUDIT>> {
        val createdByBrand = mutableMapOf<Token<BRAND>, Token<MSRP_REVIEW_AUDIT>>()
        for (assignment in assignments) {
            val draft = assignment.reviewItem as? ReviewItemAssignment.NewReviewInNewAudit ?: continue
            createdByBrand.getOrPut(draft.brandToken) {
                auditFactory.create(session = session, brandToken = draft.brandToken).token
            }
        }
        return createdByBrand
    }

    /**
     * Create one new review item per distinct new-item assignment that asked for one. The map
     * dedupes by value, so candidates the assigner decided should be reviewed together — which
     * produce value-equal `NewReviewIn…` assignments — yield exactly one review item between them.
     */
    private fun createNewReviewItems(
        session: WriteSession,
        assignments: List<MsrpReviewPriceAssignment>,
        createdAuditTokenByBrand: Map<Token<BRAND>, Token<MSRP_REVIEW_AUDIT>>,
    ): Map<ReviewItemAssignment, Token<MSRP_REVIEW_ITEM>> {
        val createdByToken = mutableMapOf<ReviewItemAssignment, Token<MSRP_REVIEW_ITEM>>()
        for (assignment in assignments) {
            val assignedReview = assignment.reviewItem
            val parentAuditToken: Token<MSRP_REVIEW_AUDIT> = when (assignedReview) {
                is ReviewItemAssignment.NewReviewInExistingAudit -> assignedReview.auditToken
                is ReviewItemAssignment.NewReviewInNewAudit -> createdAuditTokenByBrand.getValue(assignedReview.brandToken)
                is ReviewItemAssignment.ReplacePriceInExistingReviewOption,
                is ReviewItemAssignment.AttachPriceAsNewOptionToExistingReview,
                is ReviewItemAssignment.None,
                -> continue
            }
            if (!createdByToken.containsKey(assignedReview)) {
                val dbReviewItem = reviewItemFactory.create(session = session, auditToken = parentAuditToken)
                createdByToken[assignedReview] = dbReviewItem.token
            }
        }
        return createdByToken
    }

    /**
     * Insert the candidate option-row under each new or attached-to-existing review item.
     * Replacements and no-placement assignments are handled in the final pass.
     */
    private fun insertReviewItemOptionRows(
        session: WriteSession,
        assignments: List<MsrpReviewPriceAssignment>,
        createdReviewByToken: Map<ReviewItemAssignment, Token<MSRP_REVIEW_ITEM>>,
    ) {
        for (assignment in assignments) {
            val itemToken: Token<MSRP_REVIEW_ITEM> = when (val r = assignment.reviewItem) {
                is ReviewItemAssignment.AttachPriceAsNewOptionToExistingReview -> r.token
                is ReviewItemAssignment.NewReviewInExistingAudit,
                is ReviewItemAssignment.NewReviewInNewAudit,
                -> createdReviewByToken.getValue(r)
                is ReviewItemAssignment.ReplacePriceInExistingReviewOption,
                is ReviewItemAssignment.None,
                -> continue
            }
            reviewItemProductOptionFactory.create(
                session = session,
                reviewItemToken = itemToken,
                productOptionToken = assignment.candidate.productOptionToken,
                productUniversePriceToken = assignment.candidate.priceToken,
            )
        }
    }

    /**
     * Re-point existing item-option rows at the fresher candidate prices, and return the set of
     * previous-price tokens that were displaced so the caller can invalidate them in the same
     * bulk call as the other stale prices.
     */
    private fun applyPriceReplacements(
        session: WriteSession,
        assignments: List<MsrpReviewPriceAssignment>,
    ): Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        val pendingPriceReplacements = assignments.mapNotNull { assignment ->
            val targetReview = assignment.reviewItem as? ReviewItemAssignment.ReplacePriceInExistingReviewOption
                ?: return@mapNotNull null
            ReviewItemOptionPriceReplacement(
                reviewItemToken = targetReview.token,
                productOptionToken = assignment.candidate.productOptionToken,
                newPriceToken = assignment.candidate.priceToken,
            )
        }
        if (pendingPriceReplacements.isEmpty()) return setOf()

        val dbReviewItemProductOptionByReviewAndOption =
            MsrpReviewItemProductOptionQueries.findByReviewItemsAndOptions(
                session = session,
                reviewItemTokens = pendingPriceReplacements.mapToSet { it.reviewItemToken },
                productOptionTokens = pendingPriceReplacements.mapToSet { it.productOptionToken },
            ).associateBy { it.reviewItemToken to it.productOptionToken }

        val displacedPriceTokens = mutableSetOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>()
        for (replacement in pendingPriceReplacements) {
            val dbReviewItemProductOption = dbReviewItemProductOptionByReviewAndOption
                .getValue(replacement.reviewItemToken to replacement.productOptionToken)
            displacedPriceTokens += dbReviewItemProductOption.productUniversePriceToken
            dbReviewItemProductOption.productUniversePriceToken = replacement.newPriceToken
            session.update(dbReviewItemProductOption)
        }
        return displacedPriceTokens
    }

    /**
     * Invalidate every price that is no longer relevant after this tick, tagging each with the
     * `reviewStatus` reason it left the pipeline:
     *
     *  - Prices displaced by a re-point ([displacedPriceTokens]) are superseded by a fresher
     *    price on the same review option, so they get `SKIPPED_NEWER_PRICE_AVAILABLE`.
     *  - Candidate prices the assigner left unenqueued (their brand has an audit that can no
     *    longer accept new reviews) get `SKIPPED_AUDIT_IN_PROGRESS`.
     */
    private fun invalidateUnassignedAndDisplacedPrices(
        session: WriteSession,
        assignments: List<MsrpReviewPriceAssignment>,
        displacedPriceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ) {
        msrpReviewPriceInvalidator.markPricesInvalid(
            session = session,
            priceTokens = displacedPriceTokens,
            reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_NEWER_PRICE_AVAILABLE,
        )
        val unassignedCandidatePriceTokens = assignments
            .filter { it.reviewItem is ReviewItemAssignment.None }
            .mapToSet { it.candidate.priceToken }
        msrpReviewPriceInvalidator.markPricesInvalid(
            session = session,
            priceTokens = unassignedCandidatePriceTokens,
            reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_AUDIT_IN_PROGRESS,
        )
    }

    private data class ReviewItemOptionPriceReplacement(
        val reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val newPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    )
}
