package com.faire.core.jobqueue

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private val logger = Logger.getLogger(ProductArea.JOBS)

/**
 * Utility for managing background lock refresh to prevent lock expiration during long-running operations.
 *
 * This class helps job handlers maintain locks for extended periods by automatically refreshing
 * them in a background thread at regular intervals, while providing a mechanism to detect if
 * the lock is lost during execution.
 */
@Singleton
class BackgroundLockRefresher @Inject internal constructor(
    @ForBackgroundLockRefresh private val lockRefreshExecutorService: ScheduledExecutorService,
) {
    /**
     * Executes a block of code with automatic background lock refresh.
     *
     * Schedules a background task using the given executor that periodically calls [lockRefresher.refreshLockOrThrow()]
     * at the specified interval. If any refresh attempt fails, the lock checking function will
     * throw an exception when called, allowing the main execution to detect lock loss and abort gracefully.
     *
     * The scheduled task is automatically cancelled when this method returns, whether
     * the block completes normally or throws an exception.
     *
     * @param lockName Identifier for the lock, used in logging
     * @param lockRefresher The lock refresher to call periodically
     * @param refreshIntervalSeconds How often to refresh the lock, in seconds. Must be at least 10 seconds to avoid overwhelming the
     * executor.
     * @param block The main work to execute, receives a function to check if the lock was lost
     * @return The result of executing the block
     *
     * @throws Any exception thrown by the block is propagated
     *
     * Example usage:
     * ```kotlin
     * backgroundLockRefresher.withLockRefreshInBackground("my-job", lockRefresher, 300) { throwIfLockWasLost ->
     *     doSomeWork()
     *     throwIfLockWasLost()
     *     doMoreWork()
     *     "result"
     * }
     * ```
     */
    fun <T> withLockRefreshInBackground(
        lockName: String,
        lockRefresher: JobLocker.LockRefresher,
        refreshIntervalSeconds: Long,
        block: (throwIfLockWasLost: () -> Unit) -> T,
    ): T {
        // refreshLockOrThrow P99 latency is 2.7ms so 10 seconds interval supports up to ~3.7k parallel operations per thread.
        require(refreshIntervalSeconds >= 10) { "Refresh interval must be greater than or equal to 10 seconds" }

        val lockLost = AtomicBoolean(false)

        val scheduledFuture = lockRefreshExecutorService.scheduleAtFixedRate(
            {
                try {
                    lockRefresher.refreshLockOrThrow()
                    logger.debug { "Successfully refreshed lock for $lockName" }
                } catch (e: Exception) {
                    logger.error(e) { "Failed to refresh lock for $lockName" }
                    lockLost.set(true)
                }
            },
            0,
            refreshIntervalSeconds,
            TimeUnit.SECONDS,
        )

        try {
            return block {
                check(!lockLost.get()) { "Lock $lockName could not be refreshed during execution" }
            }
        } finally {
            scheduledFuture.cancel(false)
        }
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    annotation class ForBackgroundLockRefresh
}
