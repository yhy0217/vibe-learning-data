package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.catalogs.post_transaction_work.PostTransactionWorkKey
import com.faire.catalogs.post_transaction_work.settings.CatalogsPostTransactionWorkSetting
import com.faire.cluster.LeadershipProvider
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock

private val logger = Logger.getLogger(ProductArea.COCKROACH_DB)
private val minimumInterval = Duration.ofSeconds(1)
private val maximumInterval = Duration.ofSeconds(5)
private val runDuration = Duration.ofMinutes(2)
private const val MAX_CONSECUTIVE_FAILURES = 3
private const val NANOS_PER_MILLI = 1_000_000L

@TagProductArea(ProductArea.COCKROACH_DB)
@Singleton
internal class PtwKafkaCanaryTask @Inject constructor(
    private val settings: Settings,
    private val clock: Clock,
    private val leadershipProvider: LeadershipProvider,
    private val transactor: Transactor,
    private val canary: PtwKafkaCanaryPublisher,
) : Task {
    private val lock = ReentrantLock()
    private var lastAttemptNanos: Long? = null

    override fun doWork() {
        if (!lock.tryLock()) {
            return
        }
        try {
            runWindow()
        } finally {
            lock.unlock()
        }
    }

    private fun runWindow() {
        val deadlineNanos = clock.nanoTime() + runDuration.toNanos()
        val runId = UUID.randomUUID()
        var sequence = 0
        var consecutiveFailures = 0

        while (shouldRun()) {
            val interval = interval()
            if (!waitUntilCadence(interval, deadlineNanos) || !shouldRun()) {
                return
            }
            val attemptSequence = ++sequence
            val key = try {
                transactor.callPrimary(TransactionRetryStrategy.NO_RETRIES) { session ->
                    canary.publish(session, runId, attemptSequence)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            } catch (e: Exception) {
                lastAttemptNanos = clock.nanoTime()
                consecutiveFailures++
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    throw e
                }
                logPublishFailure(e, runId, attemptSequence, consecutiveFailures)
                continue
            }
            lastAttemptNanos = clock.nanoTime()
            consecutiveFailures = 0
            logCommitted(key, runId, attemptSequence)
        }
    }

    private fun shouldRun(): Boolean =
        leadershipProvider.isLeader() &&
            settings.get(CatalogsPostTransactionWorkSetting.CATALOGS_PTW_KAFKA_SHADOW_ENABLED)

    private fun waitUntilCadence(interval: Duration, deadlineNanos: Long): Boolean {
        val nowNanos = clock.nanoTime()
        val remainingWindowNanos = deadlineNanos - nowNanos
        if (remainingWindowNanos <= 0L) {
            return false
        }
        val previousNanos = lastAttemptNanos ?: return true
        val elapsedNanos = nowNanos - previousNanos
        if (elapsedNanos < 0L) {
            return true
        }
        val waitNanos = interval.toNanos() - elapsedNanos
        if (waitNanos <= 0L) {
            return true
        }
        if (waitNanos >= remainingWindowNanos) {
            return false
        }
        try {
            clock.sleepInterruptibly(waitNanos / NANOS_PER_MILLI, (waitNanos % NANOS_PER_MILLI).toInt())
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return false
        }
        return true
    }

    private fun interval(): Duration {
        val interval = settings.get(CatalogsPostTransactionWorkSetting.CATALOGS_PTW_KAFKA_CANARY_CADENCE).duration
        check(interval in minimumInterval..maximumInterval) { "PTW Kafka canary interval must be 1–5 seconds" }
        return interval
    }

    private fun logCommitted(key: PostTransactionWorkKey, runId: UUID, sequence: Int) {
        logger.info(
            "Committed a PTW Kafka canary row",
            metadata = CustomLogDetails.metadata(
                "shadow_run_id" to runId.toString(),
                "shadow_probe_id" to key.workId.toString(),
                "shadow_claim_bucket" to key.claimBucket,
                "shadow_sequence" to sequence,
            ),
        )
    }

    private fun logPublishFailure(
        error: Exception,
        runId: UUID,
        sequence: Int,
        consecutiveFailures: Int,
    ) {
        logger.error(
            error,
            "Failed to publish a PTW Kafka canary row",
            metadata = CustomLogDetails.metadata(
                "shadow_run_id" to runId.toString(),
                "shadow_sequence" to sequence,
                "consecutive_failures" to consecutiveFailures,
            ),
        )
    }
}
