package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Claimant
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ScavengerSweepDuration
import com.faire.cluster.leasing.task.LeasedRepeatedTask
import com.faire.cluster.leasing.task.LeasedRepeatedTaskService
import com.faire.core.executors.FaireExecutors
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.squareup.wire.Message
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

private val SCAVENGE_INTERVAL: Duration = Duration.standardSeconds(30)

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

/**
 * Backstop sweeper that decouples throughput from coverage for durable work.
 *
 * The per-lease [Worker]s scale parallelism with the fleet: a queue's buckets are split into lease slots and the
 * cluster balancer spreads the slots across worker pods, so more pods (and a higher lease count) sweep more buckets at
 * once. The catch is coverage when the fleet is small. The balancer caps how many leases a pod holds and sizes each
 * pod's share against the live pod count, and these leases can only be held by pods that run the poll loop, so when the
 * worker floor drops below a queue's lease count -- an overnight scale-down against a lease count tuned for daytime
 * load -- some leases stay unheld, their buckets go unswept, and due work there waits hours until a pod picks the lease
 * back up (CPU autoscaling does not step in, since a starved bucket burns no CPU).
 *
 * This runs on a single pod under its own lease ([PostTransactionWorkScavengerService], a `leaseCount = 1` lease any
 * one pod can always cover) and sweeps the whole shard space on a slow cadence ([SCAVENGE_INTERVAL]). When the fleet is
 * large the per-lease owners claim everything first and this finds little; when it is scaled down this drains the
 * orphaned buckets within one cadence instead of letting work languish. So the lease count stays a pure throughput
 * knob and coverage of every bucket is guaranteed no matter how far the fleet scales down.
 *
 * It reuses [Worker.scavengeAllBuckets] (and through it [Worker.pollBucket]), so claiming, coalescing, dispatch,
 * retries, and metrics are identical to the hot path. Running concurrently with an owner on the same bucket is safe:
 * claims are atomic and a subject with a live claim is skipped, so at worst the scavenger does a little redundant claim
 * work. Its workers dispatch serially (no handler pool) since the backstop is not the throughput path; if it ever lags
 * behind overnight accumulation, give the workers parallel dispatch. Its claims are tagged claimant = SCAVENGER
 * on [PostTransactionWorkMetrics.ClaimOutcome] (and on [PostTransactionWorkMetrics.PickupLatency] for the due rows).
 */
@Singleton
internal class PostTransactionWorkScavenger @Inject constructor(
    private val configs: Set<@JvmSuppressWildcards PostTransactionWorkQueueConfig<*>>,
    store: PostTransactionWorkStore,
    connectionScope: ConnectionScope,
    clock: Clock,
    tracer: Tracer,
    faireExecutors: FaireExecutors,
) : LeasedRepeatedTask {
    // One serial worker per queue, built up front. dispatchInParallel = false means no handler pool is allocated, so
    // holding a worker per queue on every job pod -- not just the one that wins the lease -- stays cheap.
    private val workers: Map<String, Worker<*>> = buildMap {
        for (config in configs) {
            put(config.queueName, buildWorker(config, store, connectionScope, clock, tracer, faireExecutors))
        }
    }

    override fun doWork(leaseIndex: Int) {
        for (config in configs) {
            if (Thread.currentThread().isInterrupted) return

            try {
                ScavengerSweepDuration.track(config.queueName) {
                    workers.getValue(config.queueName).scavengeAllBuckets()
                }
            } catch (e: Exception) {
                logger.warn(
                    e,
                    "Failed to scavenge durable-work queue",
                    CustomLogDetails.metadata("queueName" to config.queueName),
                )
            }
        }
    }

    override fun delay(): Duration = SCAVENGE_INTERVAL

    private fun <T : Message<T, *>> buildWorker(
        config: PostTransactionWorkQueueConfig<T>,
        store: PostTransactionWorkStore,
        connectionScope: ConnectionScope,
        clock: Clock,
        tracer: Tracer,
        faireExecutors: FaireExecutors,
    ): Worker<T> = Worker(
        config = config,
        store = store,
        connectionScope = connectionScope,
        clock = clock,
        tracer = tracer,
        faireExecutors = faireExecutors,
        dispatchInParallel = false,
        claimant = Claimant.SCAVENGER,
    )
}

/** Runs [PostTransactionWorkScavenger] on whichever single pod holds its lease. */
@Singleton
internal class PostTransactionWorkScavengerService @Inject constructor(
    scavenger: PostTransactionWorkScavenger,
) : LeasedRepeatedTaskService(
    leasedRepeatedTask = scavenger,
    domain = "durable-work-scavenger",
    leaseCount = 1,
)
