package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.persistence.ReadSession

/**
 * Validates that an MSRP review audit is still in a state where its review items may be edited.
 * Rejects the request with a 400 on the first violation.
 */
internal object MsrpReviewAuditStateValidator {
    /**
     * Confirms the audit is in an active state. An audit handed off to the brand is terminal, so its
     * review items can no longer be edited.
     */
    fun validateAuditIsActive(session: ReadSession, dbAudit: DbMsrpReviewAudit) {
        requireRequest(dbAudit.state in MsrpReviewAuditState.ACTIVE_STATES) {
            "MSRP review audit ${dbAudit.token} is not in an active state and cannot be edited"
        }
    }
}
