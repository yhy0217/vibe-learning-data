@file:TagProductArea(ProductArea.COCKROACH_DB)

package com.faire.catalogs.post_transaction_work.backfill

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts durable-work rows the dead-letter re-enqueue backfill resets to pending, per queue and run mode.
 *
 * A wet run records the rows actually re-enqueued; a dry run records the rows it would have. Together with Backfila's
 * own run history this makes a heal auditable: which queues, how many rows, and whether the run was real.
 */
internal object PostTransactionWorkReEnqueueBackfillMetric : LongCounterMetric<PostTransactionWorkReEnqueueBackfillMetric>(
    MetricDefinition(
        name = "faire.post_transaction_work.re_enqueue",
        description = "Counts durable post-transaction work rows re-enqueued from dead-letter by the backfill, by queue and run mode.",
        unit = MetricUnit.ROW,
        productArea = ProductArea.COCKROACH_DB,
        labels = listOf(
            Labels.QUEUE_NAME,
            Labels.RUN,
        ),
    ),
) {
    /** Records [count] rows for [queueName]; [dryRun] tags the run mode. A non-positive [count] records nothing. */
    fun record(queueName: String, dryRun: Boolean, count: Long) {
        if (count <= 0) {
            return
        }
        record(
            count,
            Labels.QUEUE_NAME withValue queueName,
            Labels.RUN withValue (if (dryRun) Run.DRY_RUN else Run.WET_RUN),
        )
    }

    enum class Run {
        DRY_RUN,
        WET_RUN,
    }

    object Labels : MetricLabels<PostTransactionWorkReEnqueueBackfillMetric>() {
        val QUEUE_NAME = stringLabel("queue_name")
        val RUN = enumLabel<Run>("run")
    }
}
