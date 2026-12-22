package com.faire.catalogs.post_transaction_work.backfill

/**
 * Parameters for the dead-letter re-enqueue backfill.
 *
 * @property queueName the queue (job type) to re-enqueue. Blank re-enqueues every registered catalogs queue that
 *   currently has dead-lettered work; a specific value narrows the run to that one queue and must be registered.
 */
data class ReEnqueueDeadLettersParameters(
    val queueName: String = "",
)
