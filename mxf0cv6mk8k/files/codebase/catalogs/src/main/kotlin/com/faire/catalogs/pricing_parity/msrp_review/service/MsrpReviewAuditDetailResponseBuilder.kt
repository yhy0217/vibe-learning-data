package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.proto.pricing_parity.msrp_review.GetMsrpReviewAuditDetailResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewAudit
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem

/**
 * Assembles [GetMsrpReviewAuditDetailResponse] from the audit, paged item rows, and pre-fetched
 * supporting data. All logic is pure (no I/O), making this straightforward to unit-test.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object MsrpReviewAuditDetailResponseBuilder {

    fun buildResponse(
        session: ReadSession,
        wireAdapter: WireAdapter,
        dbAudit: DbMsrpReviewAudit,
        dbItemPage: QueryResultWithTotalCount<DbMsrpReviewItem>,
        pageNumber: Int,
        pageSize: Int,
        brandName: String?,
        context: MsrpReviewResponseCommonContext?,
        reviewerFullNameByToken: Map<Token<USER>, String?>,
        numberOfItemsRequiringReviewByBpo: Long,
        numberOfItemsRequiringReviewByQa: Long,
        hasEscalatedItems: Boolean,
    ): GetMsrpReviewAuditDetailResponse {
        val reviewItems: List<MsrpReviewItem> = if (context == null) {
            listOf()
        } else {
            MsrpReviewResponseItemBuilder.buildReviewItems(
                session = session,
                wireAdapter = wireAdapter,
                dbItems = dbItemPage.results,
                initialReviewerFullNameByToken = reviewerFullNameByToken,
                qaReviewerFullNameByToken = reviewerFullNameByToken,
                dbOptionsByItemToken = context.dbOptionsByItemToken,
                productSummaryByToken = context.productSummaryByToken,
                faireMsrpPriceByOptionToken = context.faireMsrpPriceByOptionToken,
                productUniversePricesByToken = context.productUniversePricesByToken,
            )
        }

        val paginationData = dbItemPage.createPaginationData(
            pageNumber = pageNumber.toLong(),
            pageSize = pageSize.toLong(),
        )

        val auditProto = MsrpReviewAudit(
            token = dbAudit.token.id,
            brandToken = dbAudit.brandToken.id,
            brandName = brandName,
            state = dbAudit.state.toProtoState(),
            isPaused = dbAudit.isPaused,
            hasEscalatedItems = hasEscalatedItems,
            reviewsCompletedAt = dbAudit.reviewsCompletedAt?.millis,
            readyForBrandAt = dbAudit.readyForBrandAt?.millis,
            createdAt = dbAudit.createdAt.millis,
            updatedAt = dbAudit.updatedAt.millis,
        )

        return GetMsrpReviewAuditDetailResponse(
            audit = auditProto,
            msrpReviewItems = reviewItems,
            paginationData = paginationData,
            numberOfItemsRequiringReviewByBpo = numberOfItemsRequiringReviewByBpo,
            numberOfItemsRequiringReviewByQa = numberOfItemsRequiringReviewByQa,
            source = context?.source,
        )
    }
}
