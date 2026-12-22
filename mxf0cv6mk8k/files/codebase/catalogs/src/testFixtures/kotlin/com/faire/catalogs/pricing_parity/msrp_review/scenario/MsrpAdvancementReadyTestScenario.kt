package com.faire.catalogs.pricing_parity.msrp_review.scenario
import com.faire.catalogs.pricing_parity.msrp_review.audit.InitialReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.InitialReviewAuditTestScenarioBuilder
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils
import com.faire.catalogs.pricing_parity.msrp_review.audit.ReadyForBrandAuditTestScenarioBuilder
import com.faire.catalogs.pricing_parity.msrp_review.audit.ReadyForBrandReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.SecondaryReviewAudit
import com.faire.catalogs.pricing_parity.msrp_review.audit.SecondaryReviewAuditTestScenarioBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.jobqueue.TestJobPublisher
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A collection of audits each poised at a decision point the advancement job must resolve, without
 * having been advanced: initial-review audits ready to advance (one cleanly, one still blocked by an
 * escalation), QA-complete secondary-review audits (one cleanly, one blocked by a QA escalation), a
 * terminal already-handed-off audit, and bypass audits with a partial and a full review sample. Lets
 * advancement-job tests drive the advancement decision for each state from a single scenario.
 */
internal class MsrpAdvancementReadyTestScenario(
    val initialReviewer: AdminUserTester,
    val qaReviewer: AdminUserTester,
    val opsReviewer: AdminUserTester,
    val secondaryReviewAllQaCompleted: SecondaryReviewAudit,
    val secondaryReviewAllQaCompletedWithEscalation: SecondaryReviewAudit,
    val readyForBrandReview: ReadyForBrandReviewAudit,
    val initialReviewReadyToAdvance: InitialReviewAudit,
    val initialReviewAdvancementBlockedByEscalation: InitialReviewAudit,
    val bypassPartialSample: InitialReviewAudit,
    val bypassFullSample: InitialReviewAudit,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val utils: MsrpReviewTestScenarioUtils,
        private val initialReviewAuditBuilder: InitialReviewAuditTestScenarioBuilder,
        private val secondaryReviewAuditBuilder: SecondaryReviewAuditTestScenarioBuilder,
        private val readyForBrandAuditBuilder: ReadyForBrandAuditTestScenarioBuilder,
        private val jobPublisher: TestJobPublisher,
    ) : TestScenarioFactory<MsrpAdvancementReadyTestScenario>() {
        override fun create(): MsrpAdvancementReadyTestScenario {
            val initialReviewer = utils.createInitialReviewer()
            val qaReviewer = utils.createQaReviewer()
            val opsReviewer = utils.createOpsReviewer()

            // Each audit is left with no claimable items, so build order does not affect the global,
            // oldest-first claim ordering.
            val secondaryReviewAllQaCompleted =
                secondaryReviewAuditBuilder.buildAllQaCompleted(initialReviewer, qaReviewer, escalateOneAtQa = false)
            val secondaryReviewAllQaCompletedWithEscalation =
                secondaryReviewAuditBuilder.buildAllQaCompleted(initialReviewer, qaReviewer, escalateOneAtQa = true)
            val readyForBrandReview = readyForBrandAuditBuilder.build(initialReviewer, qaReviewer)
            val initialReviewReadyToAdvance =
                initialReviewAuditBuilder.buildReadyToAdvance(initialReviewer, opsReviewer)
            val initialReviewAdvancementBlockedByEscalation =
                initialReviewAuditBuilder.buildAdvancementBlockedByEscalation(initialReviewer)
            val bypassPartialSample = initialReviewAuditBuilder.buildBypassPartialSample(initialReviewer)
            val bypassFullSample = initialReviewAuditBuilder.buildBypassFullSample(initialReviewer)

            jobPublisher.reset()

            return MsrpAdvancementReadyTestScenario(
                initialReviewer = initialReviewer,
                qaReviewer = qaReviewer,
                opsReviewer = opsReviewer,
                secondaryReviewAllQaCompleted = secondaryReviewAllQaCompleted,
                secondaryReviewAllQaCompletedWithEscalation = secondaryReviewAllQaCompletedWithEscalation,
                readyForBrandReview = readyForBrandReview,
                initialReviewReadyToAdvance = initialReviewReadyToAdvance,
                initialReviewAdvancementBlockedByEscalation = initialReviewAdvancementBlockedByEscalation,
                bypassPartialSample = bypassPartialSample,
                bypassFullSample = bypassFullSample,
            )
        }
    }
}
