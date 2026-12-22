// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.listing_quality

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import java.time.Duration

object ProductListingQualityModule : KAbstractModule() {
    override fun configure() {
        install(
            TaskConfiguration
                .builder<FetchResolvedListingQualityIssuesTask>()
                .withFixedRate(Duration.ofHours(1))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(20))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ApplyListingQualityResolutionAttributionJob>()
                .queueName("apply-listing-quality-resolution-attribution")
                .jobPriority(JobPriority.LOW)
                .handlerClass<ApplyListingQualityResolutionAttributionJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )
    }
}
