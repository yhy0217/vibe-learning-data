package com.faire.carts.brand_cart_details

import com.faire.carts.CartSetting.MAX_BRAND_CART_DETAILS_RECOMPUTE_JOBS_PER_BATCH
import com.faire.carts.CartSetting.MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject

@TagProductArea(ProductArea.CART)
internal abstract class IdentifyEntitiesForBrandCartDetailsRecomputeJobHandler<T : TokenType> :
    JobHandler<IdentifyEntitiesForBrandCartDetailsRecomputeJob<T>> {

    abstract val origin: BrandCartDetailsRecomputeOrigin

    @Inject
    protected lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var settings: Settings

    abstract fun getPaginatedBrandCartTokens(
        entityTokens: Set<Token<T>>,
        startToken: Token<BRAND_CART>?,
        maxResults: Int,
    ): Set<Token<BRAND_CART>>

    abstract fun createNextJob(entityTokens: Set<Token<T>>, cursor: Token<BRAND_CART>?): IdentifyEntitiesForBrandCartDetailsRecomputeJob<T>

    override fun handle(job: IdentifyEntitiesForBrandCartDetailsRecomputeJob<T>): JobRun {
        val maxEntitiesPerJob = settings.get(MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB)

        if (job.entityTokens.size > maxEntitiesPerJob) {
            return JobRun.abort(
                message = "Received ${job.entityTokens.size} tokens which exceeds the maximum of $maxEntitiesPerJob. " +
                    "Please chunk the tokens into batches before publishing.",
            )
        }

        val nextBrandCartToken = publishBrandCartDetailsRecomputeJobs(job.entityTokens, job.cursor)

        if (nextBrandCartToken != null) {
            jobPublisher.publish(createNextJob(job.entityTokens, nextBrandCartToken))
        }

        return JobRun.done()
    }

    private fun publishBrandCartDetailsRecomputeJobs(tokens: Set<Token<T>>, cursor: Token<BRAND_CART>?): Token<BRAND_CART>? {
        val maxEntitiesPerJob = settings.get(MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB)
        val maxJobsPerBatch = settings.get(MAX_BRAND_CART_DETAILS_RECOMPUTE_JOBS_PER_BATCH)
        val maxResults = maxEntitiesPerJob * maxJobsPerBatch

        val brandCartTokens = getPaginatedBrandCartTokens(tokens, cursor, maxResults = maxResults + 1)

        brandCartTokens.asSequence()
            .take(maxResults)
            .chunked(maxEntitiesPerJob)
            .map { SystemRecomputeBrandCartDetailsJob(brandCartTokens = it.toSet(), origin = origin) }
            .chunked(maxJobsPerBatch)
            .forEach { jobPublisher.publishInBatch(it.toList()) }

        return if (brandCartTokens.size > maxResults) brandCartTokens.last() else null
    }
}
