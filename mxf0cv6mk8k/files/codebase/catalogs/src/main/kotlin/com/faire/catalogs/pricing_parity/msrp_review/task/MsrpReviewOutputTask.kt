package com.faire.catalogs.pricing_parity.msrp_review.task
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewOutputJob
import com.faire.catalogs.settings.MsrpReviewSettings
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Leader-scheduled task that publishes one [MsrpReviewOutputJob] per audit eligible for MSRP
 * review output writeback.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewOutputTask @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        val processAuditsWithReviewsCompletedBefore = clock.currentDateTime().minusHours(
            settings.get(MsrpReviewSettings.MSRP_REVIEW_OUTPUT_DELAY_HOURS),
        )
        val auditTokens = transactor.callPrimaryReadOnly { session ->
            MsrpReviewAuditQueries.findAuditTokensEligibleForOutput(
                session = session,
                reviewsCompletedBefore = processAuditsWithReviewsCompletedBefore,
            )
        }
        for (auditToken in auditTokens) {
            jobPublisher.publish(MsrpReviewOutputJob(auditToken = auditToken))
        }
    }
}
