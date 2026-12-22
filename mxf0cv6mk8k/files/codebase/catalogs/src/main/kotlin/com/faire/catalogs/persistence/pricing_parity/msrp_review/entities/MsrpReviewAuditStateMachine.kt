package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.StateMachine

/**
 * Legal state transitions for [DbMsrpReviewAudit], applied via
 * [DbMsrpReviewAudit.transitionState].
 *
 * Edges:
 * - [MsrpReviewAuditState.IN_INITIAL_REVIEW] → [MsrpReviewAuditState.IN_SECONDARY_REVIEW] (QA required)
 * - [MsrpReviewAuditState.IN_INITIAL_REVIEW] → [MsrpReviewAuditState.REVIEWS_COMPLETED] (sample size is zero; skip QA)
 * - [MsrpReviewAuditState.IN_SECONDARY_REVIEW] → [MsrpReviewAuditState.IN_INITIAL_REVIEW] (reset to initial review)
 * - [MsrpReviewAuditState.IN_SECONDARY_REVIEW] → [MsrpReviewAuditState.REVIEWS_COMPLETED]
 * - [MsrpReviewAuditState.REVIEWS_COMPLETED] → [MsrpReviewAuditState.IN_INITIAL_REVIEW] (reset to initial review)
 * - [MsrpReviewAuditState.REVIEWS_COMPLETED] → [MsrpReviewAuditState.READY_FOR_BRAND]
 * - [MsrpReviewAuditState.READY_FOR_BRAND] is terminal
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object MsrpReviewAuditStateMachine :
    StateMachine<MsrpReviewAuditState, DbMsrpReviewAudit> by machine

private val machine =
    StateMachine.create<MsrpReviewAuditState, DbMsrpReviewAudit>(
        taggedHostClass = MsrpReviewAuditStateMachine::class.java,
    ) {
        currentState { it.state }

        state(MsrpReviewAuditState.IN_INITIAL_REVIEW) {
            addTransition(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
            addTransition(MsrpReviewAuditState.REVIEWS_COMPLETED)
        }

        state(MsrpReviewAuditState.IN_SECONDARY_REVIEW) {
            addTransition(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            addTransition(MsrpReviewAuditState.REVIEWS_COMPLETED)
        }

        state(MsrpReviewAuditState.REVIEWS_COMPLETED) {
            addTransition(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            addTransition(MsrpReviewAuditState.READY_FOR_BRAND)
        }

        state(MsrpReviewAuditState.READY_FOR_BRAND)
    }
