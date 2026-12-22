@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Pure poll-cadence policy for the worker loop.
 *
 * The runner targets a fixed interval between cycle starts rather than a fixed gap after each cycle:
 * it sleeps only the part of [PostTransactionWorkQueueConfig.pollInterval] a cycle did not already
 * consume. A cycle that runs at least as long as the interval starts the next one immediately, so a
 * long sweep is not charged an extra idle interval on top of its own duration.
 */
internal object PostTransactionWorkPollSchedule {
    /**
     * Milliseconds to sleep after a cycle to hold a fixed cadence: [pollIntervalMillis] minus the
     * [cycleElapsedMillis] the cycle already took, floored at zero so an overrunning cycle does not
     * sleep and the next cycle begins right away.
     */
    fun remainingSleepMillis(pollIntervalMillis: Long, cycleElapsedMillis: Long): Long =
        (pollIntervalMillis - cycleElapsedMillis).coerceAtLeast(0)
}
