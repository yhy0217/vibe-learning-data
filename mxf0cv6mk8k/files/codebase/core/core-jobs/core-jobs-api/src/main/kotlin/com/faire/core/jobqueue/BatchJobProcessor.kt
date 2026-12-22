package com.faire.core.jobqueue

import com.faire.common.Token
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea

private val logger = Logger.getLogger(ProductArea.JOBS)

/**
 * Abstract class that processes batch jobs for entities of a given type.
 *
 * There are two main ways this class is intended to be implemented:
 * 1. If using a reusable pattern for querying the next batch of entity tokens, create a class that implements this
 * abstract class and override the `fetchTokens` function with your fetching query.
 * This will allow other batch jobs to reuse the same fetching logic.
 * See `BrandsBatchJobProcessor` for an example of this.
 * 2. If using a unique pattern for fetching the batch of entity tokens, create a private anonymous object directly in
 * your job handler that extends this class and overrides the `fetchTokens` function.
 * See an example below of this pattern.
 *
 * ```kotlin
 * private val jobProcessor = object : BatchJobProcessor<YourBatchJob>(jobPublisher) {
 *   override fun fetchTokens(job: YourBatchJob): List<Token<TokenType.YOUR_ENTITY>> {
 *    // Fetch the next batch of tokens using the previousCursor & batchSize from the job
 *   }
 * }
 * ```
 *
 * @param J The type of the job that implements [BatchJob].
 * @param T The type of the token for the entity.
 */
abstract class BatchJobProcessor<J : BatchJob<J, T>, T> protected constructor(private val jobPublisher: JobPublisher) {
    /**
     * Processes a batch of entity tokens. This function has two main responsibilities:
     * 1. Publish the next batch job with the last token of the current batch.
     * 2. Execute [work] on the batch of tokens.
     *
     * @param job The batch job to handle.
     * @param work A function to execute work on the batch of tokens.
     * Typically this will enqueue jobs for each token to process individual entities.
     */
    fun processBatch(job: J, work: (Collection<Token<T>>) -> Unit): JobRun {
        val tokens = fetchTokens(job)
        if (tokens.isEmpty()) return JobRun.done()

        if (tokens.size > job.batchSize) {
            logger.error {
                "${job.javaClass.simpleName} handling fetched more tokens than the batch size. " +
                    "Please ensure the query to fetch tokens is respecting the job's batch size parameter. " +
                    "[Batch size=${job.batchSize}] [Fetched tokens=${tokens.size}]"
            }
        }
        val truncatedTokens = tokens.take(job.batchSize)

        val nextJob = job.withLastEntityToken(truncatedTokens.last())
        jobPublisher.publish(nextJob)

        work(truncatedTokens)

        return JobRun.done()
    }

    /**
     * Fetches a batch of tokens for the given job.
     *
     * @param job The job for which to fetch tokens.
     * @return A batch of tokens for the job. Should be at most the size of the job's `batchSize`.
     */
    protected abstract fun fetchTokens(job: J): List<Token<T>>
}
