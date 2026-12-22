package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Composes review batches for both initial and QA review using the shared top-up logic: return the
 * reviewer's currently-held items, or claim a fresh batch and fill remaining slots from the same
 * audit.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewBatchComposer @Inject internal constructor(
    private val settings: Settings,
) {
    fun composeBatchForInitialReview(
        session: WriteSession,
        reviewerToken: Token<USER>,
        batchSize: Int,
        now: DateTime,
    ): List<DbMsrpReviewItem> {
        val graceExpiration = now.minusMinutes(settings.get(MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES))
        val dbCurrentlyAssignedItems = MsrpReviewItemQueries.findCurrentlyAssignedItemsForInitialReview(
            session = session,
            reviewerToken = reviewerToken,
            maxResults = batchSize,
            selectRequiredReviewsOnly = true,
        )
        val dbFirstBatchItems = dbCurrentlyAssignedItems.ifEmpty {
            MsrpReviewItemQueries.findUnassignedOrExpiredItemsForInitialReview(
                session = session,
                graceExpiration = graceExpiration,
                maxResults = batchSize,
                selectRequiredReviewsOnly = true,
            )
        }
        if (dbFirstBatchItems.isEmpty() || dbFirstBatchItems.size >= batchSize) return dbFirstBatchItems

        val dbTopUpItems = MsrpReviewItemQueries.findItemsByAuditForInitialReview(
            session = session,
            auditToken = dbFirstBatchItems.first().auditToken,
            excludeReviewerToken = reviewerToken,
            excludeItemTokens = dbFirstBatchItems.mapToSet { it.token },
            graceExpiration = graceExpiration,
            maxResults = batchSize - dbFirstBatchItems.size,
            selectRequiredReviewsOnly = true,
        )
        return dbFirstBatchItems + dbTopUpItems
    }

    fun composeBatchForQaReview(
        session: WriteSession,
        reviewerToken: Token<USER>,
        batchSize: Int,
        now: DateTime,
    ): List<DbMsrpReviewItem> {
        val graceExpiration = now.minusMinutes(settings.get(MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES))
        val dbCurrentlyAssignedItems = MsrpReviewItemQueries.findCurrentlyAssignedItemsForQaReview(
            session = session,
            reviewerToken = reviewerToken,
            maxResults = batchSize,
        )
        val dbFirstBatchItems = dbCurrentlyAssignedItems.ifEmpty {
            MsrpReviewItemQueries.findUnassignedOrExpiredItemsForQaReview(
                session = session,
                graceExpiration = graceExpiration,
                maxResults = batchSize,
            )
        }
        if (dbFirstBatchItems.isEmpty() || dbFirstBatchItems.size >= batchSize) return dbFirstBatchItems

        val dbTopUpItems = MsrpReviewItemQueries.findItemsByAuditForQaReview(
            session = session,
            auditToken = dbFirstBatchItems.first().auditToken,
            excludeReviewerToken = reviewerToken,
            excludeItemTokens = dbFirstBatchItems.mapToSet { it.token },
            graceExpiration = graceExpiration,
            maxResults = batchSize - dbFirstBatchItems.size,
        )
        return dbFirstBatchItems + dbTopUpItems
    }
}
