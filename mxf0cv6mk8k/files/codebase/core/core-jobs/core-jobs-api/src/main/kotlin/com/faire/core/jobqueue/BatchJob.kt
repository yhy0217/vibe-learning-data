package com.faire.core.jobqueue

import com.faire.common.Token

/**
 * Interface representing a batch job for all entities of a particular type.
 *
 * To be used with [BatchJobProcessor].
 *
 * @param J The type of the job.
 * @param T The type of the token for the entity.
 */
interface BatchJob<out J, T> : MqJob where J : BatchJob<J, T> {
    /**
     * The last token of the previous batch.
     * Used as a cursor to determine where to start the next batch.
     *
     * If null this is the first batch and will start from the beginning.
     */
    val previousCursor: Token<T>?

    /**
     * The size of the batch to be processed.
     */
    val batchSize: Int

    /**
     * Creates a new job with the last token of the current batch.
     * Used to publish the next batch job.
     *
     * @param lastToken The last token of the current batch.
     * @return A new batch job with the last token set.
     */
    fun withLastEntityToken(lastToken: Token<T>): J
}
