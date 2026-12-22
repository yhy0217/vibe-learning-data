package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class MsrpReviewAuditPauseStateWriter @Inject constructor(
    private val transactor: Transactor,
) {
    fun updatePauseState(auditToken: Token<MSRP_REVIEW_AUDIT>, shouldPause: Boolean) {
        transactor.callPrimary { session ->
            val dbAudit = MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken)
                ?: throw notFound("MSRP review audit not found: $auditToken")
            if (dbAudit.state !in MsrpReviewAuditState.ACTIVE_STATES) {
                throw badRequest("MSRP review audit $auditToken is not in an active state")
            }
            if (dbAudit.isPaused == shouldPause) return@callPrimary
            dbAudit.isPaused = shouldPause
            session.update(dbAudit)
        }
    }
}
