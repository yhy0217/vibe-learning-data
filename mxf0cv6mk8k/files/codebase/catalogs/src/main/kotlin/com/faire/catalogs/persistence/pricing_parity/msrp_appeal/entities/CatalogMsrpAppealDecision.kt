package com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities
import com.faire.api.ApiException.Companion.badRequest
import com.faire.proto.pricing_parity.msrp_review.AppealDecision

/** The decision made by a senior agent on an MSRP violation appeal. */
enum class CatalogMsrpAppealDecision {
    APPROVED,
    REJECTED,
    ;

    /** Maps this decision to the corresponding proto enum value for client-facing responses. */
    fun toAppealDecision(): AppealDecision = when (this) {
        APPROVED -> AppealDecision.APPROVED
        REJECTED -> AppealDecision.REJECTED
    }
}

/** Maps a proto [AppealDecision] to its domain enum value. Throws a 400 for unknown/null values. */
fun AppealDecision?.toCatalogMsrpAppealDecision(): CatalogMsrpAppealDecision = when (this) {
    AppealDecision.APPROVED -> CatalogMsrpAppealDecision.APPROVED
    AppealDecision.REJECTED -> CatalogMsrpAppealDecision.REJECTED
    AppealDecision.APPEAL_DECISION_UNKNOWN, null -> throw badRequest("decision must be APPROVED or REJECTED")
}
