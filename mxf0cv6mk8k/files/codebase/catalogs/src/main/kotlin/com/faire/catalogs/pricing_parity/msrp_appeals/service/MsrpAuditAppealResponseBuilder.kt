package com.faire.catalogs.pricing_parity.msrp_appeals.service
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.pricing_parity.msrp_review.MsrpAuditAppealsResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewAuditAppeal

/**
 * Assembles [MsrpAuditAppealsResponse] from paged [DbCatalogMsrpViolationAppeal] rows and their
 * pre-fetched supporting data. All logic is pure (no I/O), making this straightforward to unit-test.
 */
internal object MsrpAuditAppealResponseBuilder {

    /**
     * Builds a paginated appeals response. Brand and per-appeal supporting data are optional so
     * that an empty page can be assembled without fetching any secondary data — pass only
     * [dbAppealPage], [pageNumber], and [pageSize] in that case.
     */
    fun buildResponse(
        session: ReadSession,
        dbAppealPage: QueryResultWithTotalCount<DbCatalogMsrpViolationAppeal>,
        brandToken: Token<BRAND>? = null,
        brandName: String? = null,
        reasonsByFeedbackToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, List<CatalogMispricingResolutionReason>>? = null,
        optionCountByFeedbackToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, Long>? = null,
        resolvedCountByFeedbackToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, Long>? = null,
        sourceByFeedbackToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, MispricingIssueSource?>? = null,
        pageNumber: Int,
        pageSize: Int,
    ): MsrpAuditAppealsResponse {
        val appeals = dbAppealPage.results.map { dbAppeal ->
            val feedbackToken = dbAppeal.mispricingResolutionFeedbackToken
            MsrpReviewAuditAppeal(
                token = dbAppeal.token.id,
                brandToken = brandToken?.id,
                brandName = brandName,
                reasons = reasonsByFeedbackToken?.get(feedbackToken)
                    ?.map { it.toMispricingFeedbackReason() }
                    ?: listOf(),
                decision = dbAppeal.decision?.toAppealDecision(),
                numProductOptions = optionCountByFeedbackToken?.get(feedbackToken) ?: 0L,
                numResolvedProductOptions = resolvedCountByFeedbackToken?.get(feedbackToken) ?: 0L,
                createdAt = dbAppeal.createdAt.millis,
                decidedAt = dbAppeal.decidedAt?.millis,
                decidedByUserToken = dbAppeal.decidedByUserToken?.id,
                source = sourceByFeedbackToken?.get(feedbackToken),
            )
        }

        val paginationData = dbAppealPage.createPaginationData(
            pageNumber = pageNumber.toLong(),
            pageSize = pageSize.toLong(),
        )

        return MsrpAuditAppealsResponse(
            paginationData = paginationData,
            msrpReviewAuditAppeals = appeals,
        )
    }
}
