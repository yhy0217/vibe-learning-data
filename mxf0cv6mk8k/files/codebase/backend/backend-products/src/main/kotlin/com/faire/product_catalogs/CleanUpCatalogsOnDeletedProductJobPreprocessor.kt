@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.product_catalogs

import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import java.time.Duration

internal class CleanUpCatalogsOnDeletedProductJobPreprocessor @Inject constructor() :
    JobsPendingPublishPreprocessor<CleanUpCatalogsOnDeletedProductJob> {
    override fun prepublish(jobs: List<JobWithDelay<CleanUpCatalogsOnDeletedProductJob>>):
        List<JobWithDelay<CleanUpCatalogsOnDeletedProductJob>> {
        return jobs.groupBy { it.job.brandToken }
            .map { (brandToken, groupedJobs) ->
                JobWithDelay(
                    job = CleanUpCatalogsOnDeletedProductJob(
                        brandToken = brandToken,
                        productIds = groupedJobs.flatMap { it.job.productIds },
                    ),
                    delay = Duration.ZERO,
                )
            }
    }
}
