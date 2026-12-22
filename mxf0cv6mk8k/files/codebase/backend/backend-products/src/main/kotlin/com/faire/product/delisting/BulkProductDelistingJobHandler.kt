// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class BulkProductDelistingJobHandler @Inject constructor(
    private val productDelistingService: ProductDelistingService,
) : JobHandler<BulkProductDelistingJob> {
    override fun handle(job: BulkProductDelistingJob): JobRun {
        productDelistingService.bulkDelistProducts(
            productTokens = job.productTokens,
            brandToken = job.brandToken,
            delistingUserToken = job.delistingUserToken,
            delistReason = job.delistReason,
            comment = job.comment,
            shouldValidateBatchSize = false,
            partialReportingParty = null,
            shouldValidateNotDelisted = false,
        )

        return JobRun.done()
    }
}
