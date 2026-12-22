package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.OwnerLeaseFirstPollDelay
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.OwnerShutdownDuration
import com.faire.cluster.leasing.Lease
import com.faire.cluster.leasing.LeaseChangedListener
import com.faire.cluster.leasing.LeaseManager
import com.faire.cluster.leasing.LeasePool
import com.faire.core.executors.FaireExecutors
import com.faire.core.lifecycle.FaireLifecycleIdleService
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.squareup.wire.Message
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val STOP_TIMEOUT_MS = 30_000L

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

/**
 * Manages the lifecycle of durable post-transaction work workers.
 *
 * On startup, creates a [LeasePool] and polling thread for each registered
 * [PostTransactionWorkQueueConfig]. Lease ownership changes are tracked via a
 * [LeaseChangedListener] that converts 1-based [Lease] indices to the 0-based
 * bucket mapping the [Worker] expects. Each polling thread resolves the queue's
 * [PostTransactionWorkDynamicConfig] (reconciling the lease pool to any runtime
 * change), runs the queue's [Worker] with that config and the listener-maintained
 * map of owned leases, then sleeps only the remainder of
 * [PostTransactionWorkQueueConfig.pollInterval] so cycles start on a fixed cadence (see
 * [PostTransactionWorkPollSchedule]).
 *
 * On shutdown, signals all polling threads to stop, joins them, and releases the lease pools.
 *
 * These per-lease workers only sweep the buckets their owned leases map to. [PostTransactionWorkScavenger] is a
 * separate single-pod backstop that sweeps every bucket, so work in a lease no pod currently holds -- e.g. when the
 * fleet is scaled below the lease count -- does not languish until that lease is reacquired.
 */
@Singleton
internal class PostTransactionWorkService @Inject constructor(
    private val configs: Set<@JvmSuppressWildcards PostTransactionWorkQueueConfig<*>>,
    private val store: PostTransactionWorkStore,
    private val connectionScope: ConnectionScope,
    private val clock: Clock,
    private val leaseManager: LeaseManager,
    private val faireExecutors: FaireExecutors,
    private val tracer: Tracer,
) : FaireLifecycleIdleService() {

    private val runners = mutableListOf<QueueRunner>()

    override fun startService() {
        for (config in configs) {
            val runner = createRunner(config)
            runners.add(runner)
            runner.start()
        }
        logger.info(
            "Started post-transaction work service",
            CustomLogDetails.metadata("queueCount" to configs.size),
        )
    }

    override fun stopService() {
        // Interrupt all threads first, then join, so total shutdown is bounded
        // by one STOP_TIMEOUT_MS window rather than N sequential waits.
        for (runner in runners) {
            runner.signalStop()
        }
        for (runner in runners) {
            runner.awaitAndRelease()
        }
        runners.clear()
        logger.info("Stopped post-transaction work service")
    }

    private fun <T : Message<T, *>> createRunner(
        config: PostTransactionWorkQueueConfig<T>,
    ): QueueRunner {
        // Track owned lease indices via listener callbacks rather than polling
        // leasePool.getLeases(), matching the LeasedRepeatedTaskService pattern.
        // Lease.index is 1-based (RealLeaseManager uses 1..size), but
        // bucketsForLease expects 0-based indices (0 until claimLeases).
        val ownedLeases = ConcurrentHashMap<Int, LeaseAcquisition>()
        val requestedClaimLeases = config.dynamicConfigProvider().claimLeases
        val initialClaimLeases = PostTransactionWorkLeaseScaling.clampToValid(
            claimLeases = requestedClaimLeases,
            claimBuckets = config.shardSpace.claimBuckets,
        )
        if (initialClaimLeases != requestedClaimLeases) {
            logger.warn(
                "Clamped out-of-range durable-work claim_leases at startup",
                CustomLogDetails.metadata(
                    "queueName" to config.queueName,
                    "requested" to requestedClaimLeases,
                    "applied" to initialClaimLeases,
                    "claimBuckets" to config.shardSpace.claimBuckets,
                ),
            )
        }
        val leasePool = leaseManager.createLeasePool(
            domain = "durable-work:${config.queueName}",
            size = initialClaimLeases,
            leaseListener = object : LeaseChangedListener {
                override fun acquired(lease: Lease) {
                    ownedLeases[lease.index - 1] = LeaseAcquisition(clock.nanoTime())
                    logOwnershipChange("Acquired durable-work lease", lease)
                }

                override fun lost(lease: Lease) {
                    ownedLeases.remove(lease.index - 1)
                    logOwnershipChange("Lost durable-work lease", lease)
                }

                override fun released(lease: Lease) {
                    logOwnershipChange("Released durable-work lease", lease)
                }

                private fun logOwnershipChange(message: String, lease: Lease) {
                    logger.info(
                        message,
                        CustomLogDetails.metadata("domain" to lease.domain, "leaseIndex" to lease.index),
                    )
                }
            },
        )
        val worker = Worker(
            config = config,
            store = store,
            connectionScope = connectionScope,
            clock = clock,
            tracer = tracer,
            faireExecutors = faireExecutors,
        )
        return QueueRunner(
            config = config,
            worker = worker,
            initialLeasePool = leasePool,
            leaseManager = leaseManager,
            clock = clock,
            ownedLeases = ownedLeases,
            initialClaimLeases = initialClaimLeases,
            initialObservedDesired = requestedClaimLeases,
        )
    }

    private class LeaseAcquisition(val startedAtNanos: Long) {
        var firstPollRecorded = false
    }

    /**
     * Manages one polling thread for a single queue. Each cycle reconciles the lease pool to the
     * queue's currently requested claim_leases, then runs [Worker.runOnce], then sleeps only the
     * remainder of the poll interval (see [PostTransactionWorkPollSchedule]) so cycles start on a
     * fixed cadence rather than a fixed gap after each cycle; a cycle that overruns the interval
     * starts the next one immediately.
     */
    private class QueueRunner(
        private val config: PostTransactionWorkQueueConfig<*>,
        private val worker: Worker<*>,
        initialLeasePool: LeasePool,
        private val leaseManager: LeaseManager,
        private val clock: Clock,
        private val ownedLeases: ConcurrentMap<Int, LeaseAcquisition>,
        initialClaimLeases: Int,
        initialObservedDesired: Int,
    ) {
        @Volatile
        private var running = true

        // All three are touched only by the polling thread.
        private var leasePool: LeasePool = initialLeasePool
        private var appliedClaimLeases: Int = initialClaimLeases
        private var lastObservedDesired: Int = initialObservedDesired

        private lateinit var pollingThread: Thread

        fun start() {
            pollingThread = thread(name = "durable-work:${config.queueName}") {
                logger.info("Started polling for queue", CustomLogDetails.metadata("queueName" to config.queueName))
                while (running) {
                    val cycleStartMillis = clock.currentTimeMillis()
                    try {
                        val dynamicConfig = resolveDynamicConfig()
                        val acquisitions = LinkedHashMap(ownedLeases)
                        worker.runOnce(
                            dynamicConfig = dynamicConfig,
                            ownedLeaseIndices = acquisitions.keys.toList(),
                            onLeasePolled = { leaseIndex ->
                                recordFirstPoll(leaseIndex, acquisitions.getValue(leaseIndex))
                            },
                        )
                    } catch (e: Exception) {
                        logger.warn(
                            e,
                            "Unexpected error in worker poll cycle",
                            CustomLogDetails.metadata("queueName" to config.queueName),
                        )
                    }

                    if (!running) break

                    val remainingMillis = PostTransactionWorkPollSchedule.remainingSleepMillis(
                        pollIntervalMillis = config.pollInterval.inWholeMilliseconds,
                        cycleElapsedMillis = clock.currentTimeMillis() - cycleStartMillis,
                    )
                    if (remainingMillis > 0) {
                        try {
                            clock.sleepInterruptibly(Duration.millis(remainingMillis))
                        } catch (_: InterruptedException) {
                            // Expected at shutdown.
                        }
                    }
                }
                logger.info("Stopped polling for queue", CustomLogDetails.metadata("queueName" to config.queueName))
            }
        }

        private fun recordFirstPoll(leaseIndex: Int, acquisition: LeaseAcquisition) {
            if (acquisition.firstPollRecorded || ownedLeases[leaseIndex] !== acquisition) return

            acquisition.firstPollRecorded = true
            val durationMillis = TimeUnit.NANOSECONDS.toMillis(clock.nanoTime() - acquisition.startedAtNanos)
            OwnerLeaseFirstPollDelay.record(config.queueName, durationMillis)
        }

        /**
         * Reads the queue's current dynamic config, reconciling the lease pool to it, and returns the
         * config to run this cycle with -- its lease count is the applied (pool-consistent) value, so a
         * rejected change keeps the last valid count rather than the raw requested one.
         */
        private fun resolveDynamicConfig(): PostTransactionWorkDynamicConfig {
            val desired = config.dynamicConfigProvider()
            reconcileLeaseCount(desired.claimLeases)
            return desired.copy(claimLeases = appliedClaimLeases)
        }

        /**
         * Resizes the lease pool to [desired] when it changed and is valid. Invalid values are logged
         * and ignored so the pool keeps its current, valid size. A requested value is marked observed
         * only after it is handled without throwing, so each distinct value is evaluated once (avoiding
         * per-cycle log spam while it stays invalid) while a transient resize failure is retried on the
         * next cycle instead of being stuck until the setting changes again.
         */
        private fun reconcileLeaseCount(desired: Int) {
            if (desired == lastObservedDesired) {
                return
            }

            when (
                val decision = PostTransactionWorkLeaseScaling.resolve(
                    current = appliedClaimLeases,
                    desired = desired,
                    claimBuckets = config.shardSpace.claimBuckets,
                )
            ) {
                PostTransactionWorkLeaseScaling.Decision.NoChange -> Unit

                is PostTransactionWorkLeaseScaling.Decision.Reject -> logger.warn(
                    "Ignoring invalid durable-work claim_leases change",
                    CustomLogDetails.metadata(
                        "queueName" to config.queueName,
                        "requested" to desired,
                        "applied" to appliedClaimLeases,
                        "reason" to decision.reason,
                    ),
                )

                is PostTransactionWorkLeaseScaling.Decision.Resize -> {
                    leasePool = leaseManager.resizePool(leasePool, decision.target)
                    // resizePool releases excess leases without firing lost(), so drop stale owned indices.
                    ownedLeases.keys.removeIf { it >= decision.target }
                    appliedClaimLeases = decision.target
                    logger.info(
                        "Resized durable-work lease pool",
                        CustomLogDetails.metadata("queueName" to config.queueName, "claimLeases" to decision.target),
                    )
                }
            }

            lastObservedDesired = desired
        }

        fun signalStop() {
            running = false
            pollingThread.interrupt()
        }

        fun awaitAndRelease() {
            val startedAtNanos = clock.nanoTime()
            var pollerStopped = false
            try {
                pollingThread.join(STOP_TIMEOUT_MS)
                pollerStopped = !pollingThread.isAlive
                worker.close()
                leaseManager.releasePool(leasePool)
            } finally {
                OwnerShutdownDuration.record(
                    queueName = config.queueName,
                    durationMillis = TimeUnit.NANOSECONDS.toMillis(clock.nanoTime() - startedAtNanos),
                    pollerStopped = pollerStopped,
                )
            }
        }
    }
}
