package com.faire.catalogs.products.preorder

import com.faire.brand.BrandsBatchJobProcessor
import com.faire.catalogs.products.preorder.jobs.DeactivateExpiredPreorderProductsByBrandJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.BatchJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class BatchExpiredProductPreorderDateJob(
    override val previousCursor: Token<BRAND>?,
) : BatchJob<BatchExpiredProductPreorderDateJob, BRAND> {
    override val batchSize = 1024

    override fun withLastEntityToken(lastToken: Token<BRAND>): BatchExpiredProductPreorderDateJob {
        return copy(previousCursor = lastToken)
    }
}

@TagProductArea(ProductArea.PREORDERS)
@Singleton
internal class BatchExpiredProductPreorderDateJobHandler @Inject constructor(
    private val brandsBatchJobProcessor: BrandsBatchJobProcessor.AllBrands<BatchExpiredProductPreorderDateJob>,
    private val jobPublisher: JobPublisher,
) : JobHandler<BatchExpiredProductPreorderDateJob> {
    override fun handle(job: BatchExpiredProductPreorderDateJob): JobRun {
        return brandsBatchJobProcessor.processBatch(job) { brandTokens ->
            jobPublisher.publishInBatch(brandTokens.map { DeactivateExpiredPreorderProductsByBrandJob(it) })
        }
    }
}
