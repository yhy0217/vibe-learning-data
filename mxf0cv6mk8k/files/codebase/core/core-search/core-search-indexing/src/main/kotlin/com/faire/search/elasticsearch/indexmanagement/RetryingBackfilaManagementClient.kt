package com.faire.search.elasticsearch.indexmanagement

import app.cash.backfila.client.BackfilaManagementClient
import app.cash.backfila.client.Backfill
import app.cash.backfila.protos.service.CheckBackfillStatusResponse
import com.faire.resilience.Resilience
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString

/**
 * A wrapper around [BackfilaManagementClient] that retries requests in case of failure.
 */
internal class RetryingBackfilaManagementClient(
    private val resilience: Resilience,
    private val backfilaManagementClient: BackfilaManagementClient,
) : BackfilaManagementClient {
    override fun <B : Backfill> createAndStart(
        backfillClass: Class<B>,
        dry_run: Boolean,
        num_threads: Int?,
        parameters: Any?,
        extra_sleep_ms: Long?,
        backoff_schedule: String?,
        batch_size: Long?,
        scan_size: Long?,
        pkey_range_start: ByteString?,
        pkey_range_end: ByteString?,
    ): Long {
        return resilience.retry(maxAttempts = 3).execute("createAndStartBackfill") {
            backfilaManagementClient.createAndStart(
                backfillClass = backfillClass,
                dry_run = dry_run,
                num_threads = num_threads,
                parameters = parameters,
                extra_sleep_ms = extra_sleep_ms,
                backoff_schedule = backoff_schedule,
                batch_size = batch_size,
                scan_size = scan_size,
                pkey_range_start = pkey_range_start,
                pkey_range_end = pkey_range_end,
            )
        }
    }

    override fun checkBackfillStatus(backfill_run_id: Long): CheckBackfillStatusResponse.Status {
        return resilience.retry(maxAttempts = 3).execute("checkBackfillStatus") {
            backfilaManagementClient.checkBackfillStatus(backfill_run_id)
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val resilience: Resilience,
        private val backfilaManagementClient: BackfilaManagementClient,
    ) {
        fun create(): RetryingBackfilaManagementClient {
            return RetryingBackfilaManagementClient(
                resilience,
                backfilaManagementClient,
            )
        }
    }
}
