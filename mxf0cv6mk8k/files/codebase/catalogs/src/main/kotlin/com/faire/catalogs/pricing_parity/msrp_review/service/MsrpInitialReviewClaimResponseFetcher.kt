package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.core.Page
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForInitialReviewResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/** Assembles the `ClaimMsrpItemsForInitialReview` response for an already-claimed batch. */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpInitialReviewClaimResponseFetcher @Inject internal constructor(
    private val wireAdapter: WireAdapter,
) {
    fun fetchClaimResponse(
        session: ReadSession,
        dbItems: List<DbMsrpReviewItem>,
        reviewerToken: Token<USER>,
        startOfTodayForReviewer: DateTime,
        batchSize: Int,
    ): ClaimMsrpItemsForInitialReviewResponse {
        check(dbItems.isNotEmpty()) { "fetchClaimResponse called with empty batch" }

        val context = MsrpReviewResponseCommonContextFetcher.load(session, dbItems)
        val reviewerFullNameByToken = fetchReviewerFullNameByToken(session, dbItems)

        val stats = computeReviewStatistics(
            session = session,
            reviewerToken = reviewerToken,
            auditToken = context.auditToken,
            batchSize = batchSize,
            startOfTodayForReviewer = startOfTodayForReviewer,
        )

        val reviewItems = MsrpReviewResponseItemBuilder.buildReviewItems(
            session = session,
            wireAdapter = wireAdapter,
            dbItems = dbItems,
            initialReviewerFullNameByToken = reviewerFullNameByToken,
            qaReviewerFullNameByToken = mapOf(),
            dbOptionsByItemToken = context.dbOptionsByItemToken,
            productSummaryByToken = context.productSummaryByToken,
            faireMsrpPriceByOptionToken = context.faireMsrpPriceByOptionToken,
            productUniversePricesByToken = context.productUniversePricesByToken,
        )

        return ClaimMsrpItemsForInitialReviewResponse(
            msrpReviewItems = reviewItems,
            brandName = context.brandName,
            brandToken = context.brandToken.id,
            auditToken = context.auditToken.id,
            pageInAudit = stats.pageInAudit,
            totalPagesInAudit = stats.totalPagesInAudit,
            reviewsCompletedToday = stats.reviewsCompletedToday,
            source = context.source,
        )
    }

    private fun fetchReviewerFullNameByToken(
        session: ReadSession,
        dbItems: List<DbMsrpReviewItem>,
    ): Map<Token<USER>, String?> {
        val reviewerTokens = dbItems.mapNotNullToSet { it.initialReviewerToken }
        return UserQueries.findFullNamesByTokens(session, reviewerTokens)
    }

    private fun computeReviewStatistics(
        session: ReadSession,
        reviewerToken: Token<USER>,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        batchSize: Int,
        startOfTodayForReviewer: DateTime,
    ): ReviewStatistics {
        val totalAssignedInAudit = MsrpReviewItemQueries.countAssignedItemsForInitialReviewInAudit(
            session = session,
            auditToken = auditToken,
        )
        val totalItemsInAudit = MsrpReviewItemQueries.countTotalItemsForAudit(
            session = session,
            auditToken = auditToken,
        )
        val reviewsCompletedToday = MsrpReviewItemQueries.countInitialReviewsCompletedSince(
            session = session,
            reviewerToken = reviewerToken,
            reviewedAfter = startOfTodayForReviewer,
        )
        return ReviewStatistics(
            pageInAudit = Page.calculatePageCount(totalAssignedInAudit, batchSize.toLong()),
            totalPagesInAudit = Page.calculatePageCount(totalItemsInAudit, batchSize.toLong()),
            reviewsCompletedToday = reviewsCompletedToday,
        )
    }
}
