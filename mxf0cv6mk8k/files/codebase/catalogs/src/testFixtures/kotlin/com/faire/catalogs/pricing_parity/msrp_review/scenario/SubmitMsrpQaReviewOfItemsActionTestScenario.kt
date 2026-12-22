package com.faire.catalogs.pricing_parity.msrp_review.scenario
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
 * A QA-in-progress audit ([secondaryReview]) with QA-required items in every decision shape assigned
 * to [qaReviewer], so the submit-QA-review endpoint can be tested against that reviewer's claims.
 */
internal class SubmitMsrpQaReviewOfItemsActionTestScenario(
    val qaReviewer: AdminUserTester,
    val secondaryReview: SecondaryReviewAudit,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val utils: MsrpReviewTestScenarioUtils,
        private val secondaryReviewAuditBuilder: SecondaryReviewAuditTestScenarioBuilder,
        private val jobPublisher: TestJobPublisher,
    ) : TestScenarioFactory<SubmitMsrpQaReviewOfItemsActionTestScenario>() {
        override fun create(): SubmitMsrpQaReviewOfItemsActionTestScenario {
            val initialReviewer = utils.createInitialReviewer()
            val qaReviewer = utils.createQaReviewer()

            val secondaryReview = secondaryReviewAuditBuilder.buildWithPendingQa(initialReviewer, qaReviewer)

            jobPublisher.reset()

            return SubmitMsrpQaReviewOfItemsActionTestScenario(
                qaReviewer = qaReviewer,
                secondaryReview = secondaryReview,
            )
        }
    }
}
