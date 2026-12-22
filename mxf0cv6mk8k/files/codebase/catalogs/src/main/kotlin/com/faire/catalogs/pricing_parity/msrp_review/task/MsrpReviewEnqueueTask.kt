package com.faire.catalogs.pricing_parity.msrp_review.task
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewEnqueueJob
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Leader-scheduled task that enqueues a single [MsrpReviewEnqueueJob]. The job handler does the
 * actual work so the task itself stays a cheap, idempotent publish (mirrors the
 * AmtccClassificationUploadTask pattern).
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewEnqueueTask @Inject constructor(
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        jobPublisher.publish(MsrpReviewEnqueueJob())
    }
}
