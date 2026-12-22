package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.ListMsrpReviewAuditsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads and assembles the paginated list of MSRP review audits, applying optional filters and
 * always surfacing escalated audits first.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListMsrpReviewAuditsFetcher @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun listMsrpReviewAudits(
        brandToken: Token<BRAND>?,
        states: Set<MsrpReviewAuditState>,
        isPaused: Boolean?,
        hasEscalatedItems: Boolean?,
        pageNumber: Int,
        pageSize: Int,
    ): ListMsrpReviewAuditsResponse {
        return transactor.callReplicaReadOnly { session ->
            val dbAuditPage = MsrpReviewAuditQueries.findPaginated(
                session = session,
                brandToken = brandToken,
                states = states,
                isPaused = isPaused,
                hasEscalatedItems = hasEscalatedItems,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )

            val brandTokens = dbAuditPage.results.mapToSet { it.brandToken }
            val brandNameByToken = BrandQueries.findNamesByTokens(session, brandTokens)

            MsrpReviewAuditListResponseBuilder.buildResponse(
                dbAuditPage = dbAuditPage,
                pageNumber = pageNumber,
                pageSize = pageSize,
                brandNameByToken = brandNameByToken,
            )
        }
    }
}
