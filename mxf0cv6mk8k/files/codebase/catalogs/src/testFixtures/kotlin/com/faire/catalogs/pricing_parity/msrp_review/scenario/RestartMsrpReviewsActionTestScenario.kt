package com.faire.catalogs.pricing_parity.msrp_review.scenario
import com.faire.brands.BrandEvent
import com.faire.catalogs.pricing_parity.msrp_review.audit.CompletedReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.CompletedReviewAuditTestScenarioBuilder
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
 * A finished audit ([completedReview]) plus a separate in-initial-review audit ([initialReview])
 * whose items belong to a different audit, so the restart endpoint can be tested for both a valid
 * restart and rejection of ops comments targeting items outside the audit. [opsReviewer] is the
 * admin caller and [brand] backs the [initialReview] audit.
 */
internal class RestartMsrpReviewsActionTestScenario(
    val brand: BrandEvent,
    val opsReviewer: AdminUserTester,
    val completedReview: CompletedReviewAudit,
    val initialReview: InitialReviewAudit,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val utils: MsrpReviewTestScenarioUtils,
        private val completedReviewAuditBuilder: CompletedReviewAuditTestScenarioBuilder,
        private val initialReviewAuditBuilder: InitialReviewAuditTestScenarioBuilder,
        private val jobPublisher: TestJobPublisher,
    ) : TestScenarioFactory<RestartMsrpReviewsActionTestScenario>() {
        override fun create(): RestartMsrpReviewsActionTestScenario {
            val initialReviewer = utils.createInitialReviewer()
            val qaReviewer = utils.createQaReviewer()
            val opsReviewer = utils.createOpsReviewer()

            val completedReview = completedReviewAuditBuilder.build(initialReviewer, qaReviewer, opsReviewer)
            val initialReview = initialReviewAuditBuilder.buildInInitialReview(initialReviewer)

            jobPublisher.reset()

            return RestartMsrpReviewsActionTestScenario(
                brand = initialReview.brand,
                opsReviewer = opsReviewer,
                completedReview = completedReview,
                initialReview = initialReview,
            )
        }
    }
}
