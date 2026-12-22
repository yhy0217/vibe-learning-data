package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Read-only lookups over the current state of MSRP review audits. */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class MsrpReviewAuditStatusService @Inject internal constructor(
    private val transactor: Transactor,
) {
    /** Returns the subset of [brandTokens] with a non-terminal MSRP review audit. */
    fun findBrandsWithActiveAudit(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        return transactor.callPrimaryReadOnly { session ->
            MsrpReviewAuditQueries.findBrandTokensByStates(session, brandTokens, MsrpReviewAuditState.ACTIVE_STATES)
        }
    }
}
