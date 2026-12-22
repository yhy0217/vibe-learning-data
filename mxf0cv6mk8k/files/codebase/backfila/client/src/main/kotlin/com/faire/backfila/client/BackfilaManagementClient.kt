package com.faire.backfila.client

import app.cash.backfila.client.BackfilaManagementClient
import app.cash.backfila.protos.service.CheckBackfillStatusResponse

/**
 * Create and start a backfill with the given parameters. Returns the backfill id.
 */
inline fun <reified T : app.cash.backfila.client.Backfill> BackfilaManagementClient.createAndStartBackfill(
    dryRun: Boolean = false,
    batchSize: Long = 50,
    numThreads: Int = 5,
    parameters: Any? = null,
    extraSleepMs: Long? = null,
): Long {
    return createAndStart(
        backfillClass = T::class.java,
        dry_run = dryRun,
        num_threads = numThreads,
        batch_size = batchSize,
        parameters = parameters,
        extra_sleep_ms = extraSleepMs,
    )
}

fun BackfilaManagementClient.getBackfillStatus(
    backfillId: Long,
): CheckBackfillStatusResponse.Status {
    return checkBackfillStatus(
        backfill_run_id = backfillId,
    )
}
