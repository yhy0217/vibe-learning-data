package com.faire.catalogs.pricing_parity.msrp_review.scenario
import com.faire.catalogs.pricing_parity.msrp_review.audit.CompletedReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.CompletedReviewAuditTestScenarioBuilder
import com.faire.catalogs.pricing_parity.msrp_review.audit.InitialReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.InitialReviewAuditTestScenarioBuilder
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils
import com.faire.catalogs.pricing_parity.msrp_review.audit.SecondaryReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.SecondaryReviewAuditTestScenarioBuilder
import com.faire.jobqueue.TestJobPublisher
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A finished audit ([completedReview]), a QA-in-progress audit holding an escalated item
 * ([secondaryReview]), and an in-initial-review audit ([initialReview]), so restart-job tests can
 * exercise resetting items, de-escalating, and preserving prior de-escalations across audit states.
 */
internal class MsrpReviewRestartJobHandlerTestScenario(
    val completedReview: CompletedReviewAudit,
    val secondaryReview: SecondaryReviewAudit,
    val initialReview: InitialReviewAudit,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val utils: MsrpReviewTestScenarioUtils,
        private val completedReviewAuditBuilder: CompletedReviewAuditTestScenarioBuilder,
        private val secondaryReviewAuditBuilder: SecondaryReviewAuditTestScenarioBuilder,
        private val initialReviewAuditBuilder: InitialReviewAuditTestScenarioBuilder,
        private val jobPublisher: TestJobPublisher,
    ) : TestScenarioFactory<MsrpReviewRestartJobHandlerTestScenario>() {
        override fun create(): MsrpReviewRestartJobHandlerTestScenario {
            val initialReviewer = utils.createInitialReviewer()
            val qaReviewer = utils.createQaReviewer()
            val opsReviewer = utils.createOpsReviewer()

            val completedReview = completedReviewAuditBuilder.build(initialReviewer, qaReviewer, opsReviewer)
            val secondaryReview = secondaryReviewAuditBuilder.buildWithPendingQa(initialReviewer, qaReviewer)
            val initialReview = initialReviewAuditBuilder.buildInInitialReview(initialReviewer)

            jobPublisher.reset()

            return MsrpReviewRestartJobHandlerTestScenario(
                completedReview = completedReview,
                secondaryReview = secondaryReview,
                initialReview = initialReview,
            )
        }
    }
}
