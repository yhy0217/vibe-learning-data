package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.proto.pricing_parity.msrp_review.ListMsrpReviewAuditsResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewAudit

/**
 * Assembles [ListMsrpReviewAuditsResponse] from a paginated set of audit rows and pre-fetched
 * brand names. All logic is pure (no I/O), making this straightforward to unit-test.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object MsrpReviewAuditListResponseBuilder {

    fun buildResponse(
        dbAuditPage: QueryResultWithTotalCount<DbMsrpReviewAudit>,
        pageNumber: Int,
        pageSize: Int,
        brandNameByToken: Map<Token<BRAND>, String>,
    ): ListMsrpReviewAuditsResponse {
        val auditProtos = dbAuditPage.results.map { dbAudit ->
            MsrpReviewAudit(
                token = dbAudit.token.id,
                brandToken = dbAudit.brandToken.id,
                brandName = brandNameByToken[dbAudit.brandToken],
                state = dbAudit.state.toProtoState(),
                isPaused = dbAudit.isPaused,
                hasEscalatedItems = dbAudit.hasEscalatedItems,
                isEntireAuditEscalated = dbAudit.isEntireAuditEscalated,
                reviewsCompletedAt = dbAudit.reviewsCompletedAt?.millis,
                readyForBrandAt = dbAudit.readyForBrandAt?.millis,
                createdAt = dbAudit.createdAt.millis,
                updatedAt = dbAudit.updatedAt.millis,
            )
        }

        val paginationData = dbAuditPage.createPaginationData(
            pageNumber = pageNumber.toLong(),
            pageSize = pageSize.toLong(),
        )

        return ListMsrpReviewAuditsResponse(
            msrpReviewAudits = auditProtos,
            paginationData = paginationData,
        )
    }
}
