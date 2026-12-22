package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Backlog
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.OldestDueAge
import com.faire.cluster.leasing.task.LeasedRepeatedTask
import com.faire.cluster.leasing.task.LeasedRepeatedTaskService
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

private val SAMPLE_INTERVAL: Duration = Duration.standardSeconds(30)

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

/**
 * Samples every registered queue's [PostTransactionWorkBacklog] into the [Backlog] and [OldestDueAge] gauges.
 *
 * Runs on one pod at a time under its own lease ([PostTransactionWorkBacklogSamplerService]), separate from the worker
 * polling threads, so a stalled worker or a bucket no worker owns shows up as a growing backlog rather than as silence.
 * A queue that fails to sample is logged and skipped; the others are still sampled.
 */
@Singleton
internal class PostTransactionWorkBacklogSampler @Inject constructor(
    private val configs: Set<@JvmSuppressWildcards PostTransactionWorkQueueConfig<*>>,
    private val store: PostTransactionWorkStore,
    private val connectionScope: ConnectionScope,
    private val clock: Clock,
) : LeasedRepeatedTask {
    override fun doWork(leaseIndex: Int) {
        for (config in configs) {
            try {
                sample(config)
            } catch (e: Exception) {
                logger.warn(
                    e,
                    "Failed to sample durable-work backlog",
                    CustomLogDetails.metadata("queueName" to config.queueName),
                )
            }
        }
    }

    override fun delay(): Duration = SAMPLE_INTERVAL

    private fun sample(config: PostTransactionWorkQueueConfig<*>) {
        val now = clock.currentDateTime()
        val backlog = connectionScope.execute { connection -> store.backlog(connection, config.queueName, now) }
        Backlog.record(config, backlog)
        OldestDueAge.record(config, backlog.oldestDueAt?.let { now.millis - it.millis } ?: 0L)
    }
}

/** Runs [PostTransactionWorkBacklogSampler] on whichever single pod holds its lease. */
@Singleton
internal class PostTransactionWorkBacklogSamplerService @Inject constructor(
    sampler: PostTransactionWorkBacklogSampler,
) : LeasedRepeatedTaskService(
    leasedRepeatedTask = sampler,
    domain = "durable-work-backlog-sampler",
    leaseCount = 1,
)
