package com.faire.backfila.client

import app.cash.backfila.client.BackfilaManagementClient
import app.cash.backfila.client.Backfill
import app.cash.backfila.client.RealBackfilaManagementClient
import app.cash.backfila.protos.service.CheckBackfillStatusResponse
import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString

/**
 * Fake version of [BackfilaManagementClient] that allows overriding the status of a backfill for testing.
 */
@Singleton
class FakeBackfilaManagementClient @Inject internal constructor(
    private val realBackfilaManagementClient: RealBackfilaManagementClient,
) : BackfilaManagementClient, ResettableFake {
    private var statusToOverride: CheckBackfillStatusResponse.Status? = null

    val startedBackfills = mutableListOf<StartedBackfill>()

    override fun reset() {
        statusToOverride = null
        startedBackfills.clear()
    }

    /**
     * Represents a backfill that has been started.
     */
    data class StartedBackfill(
        val backfillClass: Class<out Backfill>,
        val dryRun: Boolean,
        val parameters: Any?,
    )

    fun setBackfillStatus(status: CheckBackfillStatusResponse.Status) {
        this.statusToOverride = status
    }

    fun clearOverriddenStatus() {
        this.statusToOverride = null
    }

    override fun checkBackfillStatus(backfill_run_id: Long): CheckBackfillStatusResponse.Status {
        if (statusToOverride != null) {
            return statusToOverride!!
        }
        return realBackfilaManagementClient.checkBackfillStatus(backfill_run_id)
    }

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
        startedBackfills.add(
            StartedBackfill(
                backfillClass = backfillClass,
                dryRun = dry_run,
                parameters = parameters,
            ),
        )

        return realBackfilaManagementClient.createAndStart(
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
