package com.faire.catalogs.pricing_parity.msrp_review.scenario
import com.faire.brands.BrandEvent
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
 * An in-initial-review audit ([initialReview]) and a QA-in-progress audit ([secondaryReview]) with
 * items in every decision shape, so the audit-detail endpoint can be tested for both audit states.
 * [brand] backs the [initialReview] audit and [initialReviewer] is the caller reading its own claims.
 */
internal class GetMsrpReviewAuditDetailActionTestScenario(
    val brand: BrandEvent,
    val initialReviewer: AdminUserTester,
    val initialReview: InitialReviewAudit,
    val secondaryReview: SecondaryReviewAudit,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val utils: MsrpReviewTestScenarioUtils,
        private val initialReviewAuditBuilder: InitialReviewAuditTestScenarioBuilder,
        private val secondaryReviewAuditBuilder: SecondaryReviewAuditTestScenarioBuilder,
        private val jobPublisher: TestJobPublisher,
    ) : TestScenarioFactory<GetMsrpReviewAuditDetailActionTestScenario>() {
        override fun create(): GetMsrpReviewAuditDetailActionTestScenario {
            val initialReviewer = utils.createInitialReviewer()
            val qaReviewer = utils.createQaReviewer()

            val secondaryReview = secondaryReviewAuditBuilder.buildWithPendingQa(initialReviewer, qaReviewer)
            val initialReview = initialReviewAuditBuilder.buildInInitialReview(initialReviewer)

            jobPublisher.reset()

            return GetMsrpReviewAuditDetailActionTestScenario(
                brand = initialReview.brand,
                initialReviewer = initialReviewer,
                initialReview = initialReview,
                secondaryReview = secondaryReview,
            )
        }
    }
}
