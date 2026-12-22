package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewEnqueueJob
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewOutputJob
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewRestartJob
import com.faire.catalogs.pricing_parity.msrp_review.task.MsrpReviewEnqueueTask
import com.faire.catalogs.pricing_parity.msrp_review.task.MsrpReviewOutputTask
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import java.time.Duration

/** Registers every leader-scheduled task in the MSRP admin-queue work stream. */
internal object MsrpReviewTasksModule : KAbstractModule() {
    override fun configure() {
        install(
            TaskConfiguration
                .builder<MsrpReviewEnqueueTask>()
                .withFixedRate(Duration.ofMinutes(5))
                .maxTimeSinceLastSuccessfulRun(Duration.ofMinutes(30))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )
        install(
            TaskConfiguration
                .builder<MsrpReviewOutputTask>()
                // Scheduled ahead of the brand outreach email sent every Tuesday at 15:00 ET.
                .withCronSchedule("0 16,17,18 * * 2") // Tuesdays at 12:00, 13:00, 14:00 ET (UTC-4/EDT; runs 1h early in EST)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(14))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<MsrpReviewEnqueueJob>()
                .queueName("msrp-review-enqueue")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MsrpReviewEnqueueJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<MsrpAuditAdvancementJob>()
                .queueName("msrp-audit-advancement")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MsrpAuditAdvancementJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<MsrpReviewOutputJob>()
                .queueName("msrp-review-output")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MsrpReviewOutputJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<MsrpReviewRestartJob>()
                .queueName("msrp-review-restart")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MsrpReviewRestartJobHandler>()
                .buildModule(),
        )
    }
}
