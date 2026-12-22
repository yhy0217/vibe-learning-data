package com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealProductOptionDecisionEnum.MsrpAppealProductOptionDecision

/** A senior agent's explicit Accept / Reject outcome on a single appealed product option. */
enum class MsrpAppealProductOptionOutcome {
    ACCEPTED,
    REJECTED,
}

/**
 * Maps a proto [MsrpAppealProductOptionDecision] to its domain value. Request validation guarantees
 * ACCEPTED or REJECTED before this runs, so UNKNOWN/null is an unreachable programmer error.
 */
fun MsrpAppealProductOptionDecision?.toMsrpAppealProductOptionOutcome(): MsrpAppealProductOptionOutcome = when (this) {
    MsrpAppealProductOptionDecision.MSRP_APPEAL_PRODUCT_OPTION_DECISION_ACCEPTED ->
        MsrpAppealProductOptionOutcome.ACCEPTED
    MsrpAppealProductOptionDecision.MSRP_APPEAL_PRODUCT_OPTION_DECISION_REJECTED ->
        MsrpAppealProductOptionOutcome.REJECTED
    MsrpAppealProductOptionDecision.MSRP_APPEAL_PRODUCT_OPTION_DECISION_UNKNOWN, null ->
        error("decision must be ACCEPTED or REJECTED")
}
