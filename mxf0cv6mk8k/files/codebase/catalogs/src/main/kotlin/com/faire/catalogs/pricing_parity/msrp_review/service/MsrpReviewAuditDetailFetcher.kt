package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.GetMsrpReviewAuditDetailResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads and assembles the per-audit detail view: the audit envelope plus a paginated list of all
 * items (regardless of review state), BPO/QA pending counts, and escalation status.
 *
 * All data loads run inside one read-only transaction.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewAuditDetailFetcher @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) {
    fun getMsrpReviewAuditDetail(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        pageNumber: Int,
        pageSize: Int,
    ): GetMsrpReviewAuditDetailResponse {
        return transactor.callReplicaReadOnly { session ->
            val dbAudit = MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken)
                ?: throw notFound(entityToken = auditToken, message = "MSRP review audit not found")

            val dbItemPage = MsrpReviewItemQueries.findItemsByAuditPaginated(
                session = session,
                auditToken = auditToken,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )

            val numberOfItemsRequiringReviewByBpo = MsrpReviewItemQueries.countItemsPendingInitialReview(
                session = session,
                auditToken = auditToken,
            )
            val numberOfItemsRequiringReviewByQa = MsrpReviewItemQueries.countItemsPendingQaReview(
                session = session,
                auditToken = auditToken,
            )
            val dbItems = dbItemPage.results
            val context = if (dbItems.isNotEmpty()) {
                MsrpReviewResponseCommonContextFetcher.load(session, dbItems)
            } else {
                null
            }
            val brandName = fetchBrandName(session, context, dbAudit.brandToken)
            val reviewerFullNameByToken = fetchReviewerNames(session, dbItemPage.results)

            MsrpReviewAuditDetailResponseBuilder.buildResponse(
                session = session,
                wireAdapter = wireAdapter,
                dbAudit = dbAudit,
                dbItemPage = dbItemPage,
                pageNumber = pageNumber,
                pageSize = pageSize,
                brandName = brandName,
                context = context,
                reviewerFullNameByToken = reviewerFullNameByToken,
                numberOfItemsRequiringReviewByBpo = numberOfItemsRequiringReviewByBpo,
                numberOfItemsRequiringReviewByQa = numberOfItemsRequiringReviewByQa,
                hasEscalatedItems = dbAudit.hasEscalatedItems,
            )
        }
    }

    private fun fetchBrandName(
        session: ReadSession,
        context: MsrpReviewResponseCommonContext?,
        brandToken: Token<BRAND>,
    ): String {
        return context?.brandName
            ?: BrandQueries.getNameAndShopCurrencyByToken(session, brandToken).name
    }

    private fun fetchReviewerNames(
        session: ReadSession,
        dbItems: List<DbMsrpReviewItem>,
    ): Map<Token<USER>, String?> {
        val reviewerTokens = dbItems.mapNotNullToSet { it.initialReviewerToken } +
            dbItems.mapNotNullToSet { it.qaReviewerToken }
        return UserQueries.findFullNamesByTokens(session, reviewerTokens)
    }
}
