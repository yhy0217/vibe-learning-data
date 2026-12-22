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
 * A single in-initial-review audit ([initialReview]) with items still pending initial review, so the
 * submit-initial-review endpoint can be tested against [initialReviewer]'s claimed items.
 */
internal class SubmitMsrpInitialReviewOfItemsActionTestScenario(
    val initialReviewer: AdminUserTester,
    val initialReview: InitialReviewAudit,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val utils: MsrpReviewTestScenarioUtils,
        private val initialReviewAuditBuilder: InitialReviewAuditTestScenarioBuilder,
        private val jobPublisher: TestJobPublisher,
    ) : TestScenarioFactory<SubmitMsrpInitialReviewOfItemsActionTestScenario>() {
        override fun create(): SubmitMsrpInitialReviewOfItemsActionTestScenario {
            val initialReviewer = utils.createInitialReviewer()
            val initialReview = initialReviewAuditBuilder.buildInInitialReview(initialReviewer)

            jobPublisher.reset()

            return SubmitMsrpInitialReviewOfItemsActionTestScenario(
                initialReviewer = initialReviewer,
                initialReview = initialReview,
            )
        }
    }
}
