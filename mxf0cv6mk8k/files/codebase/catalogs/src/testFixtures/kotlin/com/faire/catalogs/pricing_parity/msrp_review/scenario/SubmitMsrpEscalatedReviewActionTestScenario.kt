package com.faire.catalogs.pricing_parity.msrp_review.scenario
import com.faire.catalogs.pricing_parity.msrp_review.audit.InitialReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.InitialReviewAuditTestScenarioBuilder
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils
import com.faire.catalogs.pricing_parity.msrp_review.audit.SecondaryReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.SecondaryReviewAuditTestScenarioBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.jobqueue.TestJobPublisher
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A QA-in-progress audit holding a QA-escalated item ([secondaryReview]) and an in-initial-review
 * audit holding an initial-escalated item ([initialReview]), so the submit-escalated-review endpoint
 * can be tested for escalations arising from both review stages. [opsReviewer] is the escalation
 * caller.
 */
internal class SubmitMsrpEscalatedReviewActionTestScenario(
    val opsReviewer: AdminUserTester,
    val secondaryReview: SecondaryReviewAudit,
    val initialReview: InitialReviewAudit,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val utils: MsrpReviewTestScenarioUtils,
        private val secondaryReviewAuditBuilder: SecondaryReviewAuditTestScenarioBuilder,
        private val initialReviewAuditBuilder: InitialReviewAuditTestScenarioBuilder,
        private val jobPublisher: TestJobPublisher,
    ) : TestScenarioFactory<SubmitMsrpEscalatedReviewActionTestScenario>() {
        override fun create(): SubmitMsrpEscalatedReviewActionTestScenario {
            val initialReviewer = utils.createInitialReviewer()
            val qaReviewer = utils.createQaReviewer()
            val opsReviewer = utils.createOpsReviewer()

            val secondaryReview = secondaryReviewAuditBuilder.buildWithPendingQa(initialReviewer, qaReviewer)
            val initialReview = initialReviewAuditBuilder.buildInInitialReview(initialReviewer)

            jobPublisher.reset()

            return SubmitMsrpEscalatedReviewActionTestScenario(
                opsReviewer = opsReviewer,
                secondaryReview = secondaryReview,
                initialReview = initialReview,
            )
        }
    }
}
