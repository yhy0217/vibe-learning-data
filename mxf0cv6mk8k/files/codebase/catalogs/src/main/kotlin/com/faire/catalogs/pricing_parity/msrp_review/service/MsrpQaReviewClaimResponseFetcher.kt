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
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForQaReviewResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/** Assembles the `ClaimMsrpItemsForQaReview` response for an already-claimed QA batch. */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpQaReviewClaimResponseFetcher @Inject internal constructor(
    private val wireAdapter: WireAdapter,
) {
    fun fetchClaimResponse(
        session: ReadSession,
        dbItems: List<DbMsrpReviewItem>,
        reviewerToken: Token<USER>,
        startOfTodayForReviewer: DateTime,
        batchSize: Int,
    ): ClaimMsrpItemsForQaReviewResponse {
        check(dbItems.isNotEmpty()) { "fetchClaimResponse called with empty batch" }

        val context = MsrpReviewResponseCommonContextFetcher.load(session, dbItems)
        val initialReviewerFullNameByToken = fetchInitialReviewerFullNameByToken(session, dbItems)
        val qaReviewerFullNameByToken = fetchQaReviewerFullNameByToken(session, dbItems, reviewerToken)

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
            initialReviewerFullNameByToken = initialReviewerFullNameByToken,
            qaReviewerFullNameByToken = qaReviewerFullNameByToken,
            dbOptionsByItemToken = context.dbOptionsByItemToken,
            productSummaryByToken = context.productSummaryByToken,
            faireMsrpPriceByOptionToken = context.faireMsrpPriceByOptionToken,
            productUniversePricesByToken = context.productUniversePricesByToken,
        )

        return ClaimMsrpItemsForQaReviewResponse(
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

    private fun fetchInitialReviewerFullNameByToken(
        session: ReadSession,
        dbItems: List<DbMsrpReviewItem>,
    ): Map<Token<USER>, String?> {
        val reviewerTokens = dbItems.mapNotNullToSet { it.initialReviewerToken }
        return UserQueries.findFullNamesByTokens(session, reviewerTokens)
    }

    private fun fetchQaReviewerFullNameByToken(
        session: ReadSession,
        dbItems: List<DbMsrpReviewItem>,
        currentReviewerToken: Token<USER>,
    ): Map<Token<USER>, String?> {
        val reviewerTokens = dbItems.mapNotNullToSet { it.qaReviewerToken } + currentReviewerToken
        return UserQueries.findFullNamesByTokens(session, reviewerTokens)
    }

    private fun computeReviewStatistics(
        session: ReadSession,
        reviewerToken: Token<USER>,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        batchSize: Int,
        startOfTodayForReviewer: DateTime,
    ): ReviewStatistics {
        val totalAssignedInAudit = MsrpReviewItemQueries.countAssignedItemsForQaReviewInAudit(
            session = session,
            auditToken = auditToken,
        )
        val totalQaRequiredInAudit = MsrpReviewItemQueries.countQaRequiredItemsForAudit(
            session = session,
            auditToken = auditToken,
        )
        val reviewsCompletedToday = MsrpReviewItemQueries.countQaReviewsCompletedSince(
            session = session,
            reviewerToken = reviewerToken,
            reviewedAfter = startOfTodayForReviewer,
        )
        return ReviewStatistics(
            pageInAudit = Page.calculatePageCount(totalAssignedInAudit, batchSize.toLong()),
            totalPagesInAudit = Page.calculatePageCount(totalQaRequiredInAudit, batchSize.toLong()),
            reviewsCompletedToday = reviewsCompletedToday,
        )
    }
}
