package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewAudit

/** DB-side representation of where an MSRP review audit is in its lifecycle. */
enum class MsrpReviewAuditState {
    IN_INITIAL_REVIEW,
    IN_SECONDARY_REVIEW,
    REVIEWS_COMPLETED,
    READY_FOR_BRAND,
    ;

    fun toProtoState(): MsrpReviewAudit.State = when (this) {
        IN_INITIAL_REVIEW -> MsrpReviewAudit.State.IN_INITIAL_REVIEW
        IN_SECONDARY_REVIEW -> MsrpReviewAudit.State.IN_SECONDARY_REVIEW
        REVIEWS_COMPLETED -> MsrpReviewAudit.State.REVIEWS_COMPLETED
        READY_FOR_BRAND -> MsrpReviewAudit.State.READY_FOR_BRAND
    }

    companion object {
        /**
         * States an audit goes through before being handed off to the brand. A brand can
         * have at most one audit in any of these states at a time.
         */
        val ACTIVE_STATES: Set<MsrpReviewAuditState> =
            setOf(IN_INITIAL_REVIEW, IN_SECONDARY_REVIEW, REVIEWS_COMPLETED)

        fun fromProtoState(protoState: MsrpReviewAudit.State): MsrpReviewAuditState? = when (protoState) {
            MsrpReviewAudit.State.IN_INITIAL_REVIEW -> IN_INITIAL_REVIEW
            MsrpReviewAudit.State.IN_SECONDARY_REVIEW -> IN_SECONDARY_REVIEW
            MsrpReviewAudit.State.REVIEWS_COMPLETED -> REVIEWS_COMPLETED
            MsrpReviewAudit.State.READY_FOR_BRAND -> READY_FOR_BRAND
            MsrpReviewAudit.State.STATE_UNKNOWN -> null
        }
    }
}
