package com.faire.carts.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.flatMapToSet
import com.faire.core.jobqueue.AlwaysRunInTests
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val MAX_RETAILER_TOKENS_PER_JOB = 50

/** Recomputes and writes the flattened [com.faire.carts.v2.CartRetailer] projection for a batch of retailers. */
@AlwaysRunInTests("Nearly every cart read path resolves a retailer through its flattened projection.")
internal data class BatchUpsertDbRetailerFlattenedJob(
    val retailerTokens: Set<Token<RETAILER>>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.CART)
internal class BatchUpsertDbRetailerFlattenedJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val retailerFlattenedUpserter: RetailerFlattenedUpserter,
) : JobHandler<BatchUpsertDbRetailerFlattenedJob> {
    override fun handle(job: BatchUpsertDbRetailerFlattenedJob): JobRun {
        transactor.callPrimary { session ->
            retailerFlattenedUpserter.upsert(session, job.retailerTokens)
        }

        return JobRun.done()
    }

    /**
     * Publishers emit a single job with every affected retailer token; this collapses the pending jobs into one deduped
     * set of tokens and re-splits it into batches of at most [MAX_RETAILER_TOKENS_PER_JOB].
     */
    @Singleton
    internal class RebalancingPreprocessor @Inject constructor() :
        JobsPendingPublishPreprocessor<BatchUpsertDbRetailerFlattenedJob> {
        override fun prepublish(
            jobs: List<JobWithDelay<BatchUpsertDbRetailerFlattenedJob>>,
        ): List<JobWithDelay<BatchUpsertDbRetailerFlattenedJob>> {
            return jobs
                .flatMapToSet { it.job.retailerTokens }
                .chunked(MAX_RETAILER_TOKENS_PER_JOB)
                .map { JobWithDelay(BatchUpsertDbRetailerFlattenedJob(it.toSet()), Duration.ZERO) }
        }
    }
}
