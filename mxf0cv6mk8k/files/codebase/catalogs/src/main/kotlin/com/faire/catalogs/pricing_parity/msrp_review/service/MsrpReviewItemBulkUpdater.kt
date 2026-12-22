package com.faire.catalogs.pricing_parity.msrp_review.service

import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewQaHoldReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.persistence.WriteSession

private const val MARK_ITEMS_CHUNK_SIZE = 500

/**
 * Applies field updates to MSRP review items in chunked batches so large audits do not load every
 * item into a single query.
 */
internal object MsrpReviewItemBulkUpdater {
    fun markItemsAsInitialReviewRequired(
        session: WriteSession,
        itemTokens: List<Token<MSRP_REVIEW_ITEM>>,
    ) {
        updateItems(session, itemTokens) { it.initialReviewRequired = true }
    }

    fun markItemsAsQaReviewRequired(
        session: WriteSession,
        itemTokens: List<Token<MSRP_REVIEW_ITEM>>,
    ) {
        updateItems(session, itemTokens) { it.qaReviewRequired = true }
    }

    /** Routes items to a targeted QA hold: sets [DbMsrpReviewItem.qaReviewRequired] and the reason. */
    fun markItemsAsQaHoldRequired(
        session: WriteSession,
        itemTokens: List<Token<MSRP_REVIEW_ITEM>>,
        reason: MsrpReviewQaHoldReason,
    ) {
        updateItems(session, itemTokens) {
            it.qaReviewRequired = true
            it.qaHoldReason = reason
        }
    }

    /**
     * Clears a targeted QA hold's reason without touching [DbMsrpReviewItem.qaReviewRequired], so an
     * item that is independently in the random QA sample stays flagged for review.
     */
    fun clearQaHoldReason(
        session: WriteSession,
        itemTokens: List<Token<MSRP_REVIEW_ITEM>>,
    ) {
        updateItems(session, itemTokens) { it.qaHoldReason = null }
    }

    fun markItemsWithInitialReviewBypassStatus(
        session: WriteSession,
        itemTokens: List<Token<MSRP_REVIEW_ITEM>>,
        bypassStatus: MsrpReviewInitialReviewBypassStatus,
    ) {
        updateItems(session, itemTokens) { it.initialReviewBypassStatus = bypassStatus }
    }

    private inline fun updateItems(
        session: WriteSession,
        itemTokens: List<Token<MSRP_REVIEW_ITEM>>,
        update: (DbMsrpReviewItem) -> Unit,
    ) {
        for (chunk in itemTokens.chunked(MARK_ITEMS_CHUNK_SIZE)) {
            val dbItems = MsrpReviewItemQueries.findByTokens(session, chunk)
            for (dbItem in dbItems) {
                update(dbItem)
                session.update(dbItem)
            }
        }
    }
}
