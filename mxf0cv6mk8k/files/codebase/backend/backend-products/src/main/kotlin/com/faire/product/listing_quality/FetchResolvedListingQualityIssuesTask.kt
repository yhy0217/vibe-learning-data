// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.listing_quality

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Cron task runs once per hour + add buffer
private const val ISSUE_RESOLUTION_TASK_LOOK_BACK_MINUTES = 65

/** Find recently resolved issues and queue up job to apply last update sources to resolved issues */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class FetchResolvedListingQualityIssuesTask @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        transactor.callPrimaryReadOnly { session ->
            val dbResolvedIssues = ProductListingQualityIssueQueries.findIssuesResolvedSince(
                session = session,
                earliestResolvedAt = clock.currentDateTime().minusMinutes(ISSUE_RESOLUTION_TASK_LOOK_BACK_MINUTES),
            )
            jobPublisher.publishInBatch(
                dbResolvedIssues.map { issue -> ApplyListingQualityResolutionAttributionJob(issueId = issue.id) },
            )
        }
    }
}
