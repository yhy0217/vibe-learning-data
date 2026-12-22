package com.faire.catalogs.pricing_parity.msrp_review.scenario
import com.faire.catalogs.pricing_parity.msrp_review.audit.InitialReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.InitialReviewAuditTestScenarioBuilder
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.jobqueue.TestJobPublisher
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Two in-initial-review audits ordered oldest-first for the global claim flow: [initialReview] holds
 * warm-held pending items (some already claimed by [initialReviewer]) and the newer
 * [initialReviewAllPending] holds a larger set of untouched, unassigned items. Together they let
 * claim tests exercise full-batch claims, same-audit top-ups, grace-window reassignment, and paused
 * audits being skipped. [opsReviewer] pauses audits. [initialReviewSameCreatedAtAudits] are two
 * IN_INITIAL_REVIEW audits enqueued in a single tick so they share a createdAt, each holding a full
 * claim batch of unassigned, unreviewed items, to test that a reviewer who ends up holding items
 * across both equally-aged audits still re-claims a full batch from a single audit.
 */
internal class ClaimMsrpItemsForInitialReviewActionTestScenario(
    val initialReviewer: AdminUserTester,
    val opsReviewer: AdminUserTester,
    val initialReview: InitialReviewAudit,
    val initialReviewAllPending: InitialReviewAudit,
    val initialReviewSameCreatedAtAudits: List<InitialReviewAudit>,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val utils: MsrpReviewTestScenarioUtils,
        private val initialReviewAuditBuilder: InitialReviewAuditTestScenarioBuilder,
        private val jobPublisher: TestJobPublisher,
    ) : TestScenarioFactory<ClaimMsrpItemsForInitialReviewActionTestScenario>() {
        override fun create(): ClaimMsrpItemsForInitialReviewActionTestScenario {
            val initialReviewer = utils.createInitialReviewer()
            val opsReviewer = utils.createOpsReviewer()

            // Build the warm-held audit first so it stays the older, oldest-first-claimed audit, then
            // the untouched audit so it is the newer one claims divert to.
            val initialReview = initialReviewAuditBuilder.buildInInitialReview(initialReviewer)
            val initialReviewAllPending = initialReviewAuditBuilder.buildAllPending()
            val initialReviewSameCreatedAtAudits = initialReviewAuditBuilder.buildSameCreatedAtAudits()

            jobPublisher.reset()

            return ClaimMsrpItemsForInitialReviewActionTestScenario(
                initialReviewer = initialReviewer,
                opsReviewer = opsReviewer,
                initialReview = initialReview,
                initialReviewAllPending = initialReviewAllPending,
                initialReviewSameCreatedAtAudits = initialReviewSameCreatedAtAudits,
            )
        }
    }
}
