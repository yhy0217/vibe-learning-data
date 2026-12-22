package com.faire.backfila.client.throttle

import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES
import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENABLED
import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENFORCED
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.BACKFILA)
private val slowLogger = SlowLogger(logger)

/**
 * Checks allowlisted wet backfill batches in to the [DatabaseThrottler] on the RunBatch thread. A postpone delays the
 * batches after this one only when [BACKFILA_DATABASE_THROTTLER_ENFORCED] is on; otherwise the decision is only
 * recorded. A check-in that fails returns no backoff.
 */
@Singleton
@TagProductArea(ProductArea.BACKFILA)
internal class BackfillBatchCheckIn @Inject constructor(
    private val settings: Settings,
    private val databaseThrottler: DatabaseThrottler,
) {
    /** How long Backfila should wait before starting the next batch, or null for no wait. */
    fun backoffFor(backfillClassName: String, backfillId: String, dryRun: Boolean): Duration? = try {
        checkIn(backfillClassName, backfillId, dryRun)
    } catch (e: Exception) {
        slowLogger.warn(key = "backfill-check-in-failed", throwable = e) { "Database throttler check-in failed" }
        null
    }

    private fun checkIn(backfillClassName: String, backfillId: String, dryRun: Boolean): Duration? {
        if (!shouldCheckIn(backfillClassName, dryRun)) {
            return null
        }
        val context = ThrottleContext(
            workload = ThrottleWorkload.BACKFILL,
            caller = backfillClassName,
            runId = backfillId,
        )
        return when (val decision = databaseThrottler.checkIn(context)) {
            ThrottleDecision.Admit -> null
            is ThrottleDecision.Postpone ->
                decision.duration.takeIf { settings.get(BACKFILA_DATABASE_THROTTLER_ENFORCED) }
        }
    }

    private fun shouldCheckIn(backfillClassName: String, dryRun: Boolean): Boolean {
        if (dryRun) {
            return false
        }
        if (!settings.get(BACKFILA_DATABASE_THROTTLER_ENABLED)) {
            return false
        }
        return backfillClassName in settings.get(BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES)
    }
}
