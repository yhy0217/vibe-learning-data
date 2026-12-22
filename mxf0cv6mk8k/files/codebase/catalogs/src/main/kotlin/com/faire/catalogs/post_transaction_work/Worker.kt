@file:TagProductArea(ProductArea.COCKROACH_DB)

package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ClaimLeases
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ClaimOutcome
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Claimant
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Coalesced
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.DeadLetter
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.EndToEndLatency
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.OwnedLeases
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.PickupLatency
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Poll
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.PollCycleDuration
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.PollFailure
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ProcessingLatency
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Reclaim
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Reclaim.Outcome
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.ResizeableExecutorService
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.tracing.operation
import com.faire.core.tracing.setError
import com.squareup.wire.Message
import io.opentracing.Tracer
import org.joda.time.DateTime
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.time.Duration

private val logger = Logger.getLogger(ProductArea.COCKROACH_DB)

private const val UNKNOWN_ORIGIN = "unknown"

// Grace period a stopping worker gives in-flight handlers to finish before interrupting them.
private const val SHUTDOWN_GRACE_MILLIS = 5_000L

// Operation and tag keys for the per-claim handle span (see processClaim).
private const val HANDLE_OPERATION = "post_transaction_work.handle"
private const val TAG_QUEUE = "post_transaction_work.queue"
private const val TAG_PRIORITY = "post_transaction_work.priority"
private const val TAG_BUCKET = "post_transaction_work.bucket"
private const val TAG_WORK_ID = "post_transaction_work.work_id"
private const val TAG_ATTEMPT = "post_transaction_work.attempt"
private const val TAG_SUBJECT = "post_transaction_work.subject"
private const val TAG_ORIGIN = "post_transaction_work.origin"
private const val TAG_OUTCOME = "post_transaction_work.outcome"

/**
 * Polls owned lease buckets for due and reclaimable work, dispatches each item to the queue's
 * handler, and writes the outcome back to the store.
 *
 * Each worker instance is bound to one queue and holds no per-cycle state: the caller passes the
 * current [PostTransactionWorkDynamicConfig] and the owned-lease snapshot into each [runOnce] call,
 * so a lease-count change takes effect on the next poll and the bucket-to-lease mapping always
 * matches the pool. It may own a [handlerExecutor] that runs a bucket's claims in parallel, so
 * each worker is [AutoCloseable] and must be [closed][close] when its queue stops. The worker does not
 * manage lease lifecycle -- ownership is driven by a
 * [LeaseLifecycleListener][com.faire.cluster.leasing.LeaseLifecycleListener] on a separate heartbeat.
 *
 * Handler exceptions are caught and converted to retry or dead-letter outcomes based on
 * the queue's retry policy. The worker stays alive after handler failures.
 */
internal class Worker<T : Message<T, *>>(
    private val config: PostTransactionWorkQueueConfig<T>,
    private val store: PostTransactionWorkStore,
    private val connectionScope: ConnectionScope,
    private val clock: Clock,
    private val tracer: Tracer,
    faireExecutors: FaireExecutors,
    dispatchInParallel: Boolean = true,
    private val claimant: Claimant = Claimant.OWNER,
) : AutoCloseable {
    /**
     * Pool that runs a bucket's claimed handlers concurrently, built only for a queue that serializes per subject
     * ([subjectIsUnitOfWork][PostTransactionWorkQueueConfig.subjectIsUnitOfWork]); a queue without that guarantee runs
     * its batch serially and needs no pool, so this is null for it. One worker (and pool) exists per queue per pod.
     * The backstop scavenger builds its workers with dispatchInParallel = false, so it never allocates this pool and
     * runs its sweep serially -- it is not the throughput path.
     *
     * Sized to [claimBatchSize][PostTransactionWorkQueueConfig.claimBatchSize] -- the most rows one bucket poll can
     * claim, so a batch never needs more threads -- and resized each cycle to the live
     * [maxHandlerConcurrency][PostTransactionWorkDynamicConfig.maxHandlerConcurrency] by [applyHandlerConcurrency] via
     * [ResizeableExecutorService.threadCount], so concurrency is tunable at runtime without a restart. Built through
     * [FaireExecutors] so the pool carries the platform's naming, metrics, and shutdown tracking.
     */
    private val handlerExecutor: ResizeableExecutorService? = if (config.subjectIsUnitOfWork && dispatchInParallel) {
        faireExecutors.newFixedThreadPool(
            executorServiceName = "durable-work-handler:${config.queueName}",
            threadPoolSize = config.claimBatchSize,
        )
    } else {
        null
    }
    /**
     * Polls every bucket owned by [ownedLeaseIndices] under [dynamicConfig]'s lease count. Failures
     * are isolated per bucket. Records this pod's lease coverage every cycle, and how long the cycle
     * took when it owns any buckets.
     */
    fun runOnce(
        dynamicConfig: PostTransactionWorkDynamicConfig,
        ownedLeaseIndices: List<Int>,
        onLeasePolled: (Int) -> Unit = {},
    ) {
        val claimLeases = dynamicConfig.claimLeases
        // A concurrent downsize can briefly leave an owned index past the new lease count; skip it so
        // the mapping stays valid until the lease listener catches up.
        val leaseIndices = ownedLeaseIndices.filter { it in 0 until claimLeases }
        ClaimLeases.record(config.queueName, claimLeases)
        OwnedLeases.record(config.queueName, leaseIndices.size)
        if (leaseIndices.isEmpty()) {
            return
        }
        applyHandlerConcurrency(dynamicConfig.maxHandlerConcurrency)

        val startMillis = clock.currentTimeMillis()
        for (leaseIndex in leaseIndices) {
            val onBucketPolled = { onLeasePolled(leaseIndex) }
            val buckets = config.shardSpace.bucketsForLease(
                leaseIndex = leaseIndex,
                claimLeases = claimLeases,
            )
            for (bucket in buckets) {
                // Stop leasing more buckets once a shutdown interrupt reaches us, rather than claiming rows we
                // would only strand until their claims expire.
                if (Thread.currentThread().isInterrupted) {
                    return
                }
                try {
                    pollBucket(bucket, onBucketPolled)
                } catch (e: Exception) {
                    logger.warn(
                        e,
                        "Failed to poll bucket",
                        CustomLogDetails.metadata("queueName" to config.queueName, "bucket" to bucket),
                    )
                }
            }
        }
        PollCycleDuration.record(config.queueName, clock.currentTimeMillis() - startMillis)
    }

    /**
     * Sets how many handlers run at once this cycle to the live
     * [maxHandlerConcurrency][PostTransactionWorkDynamicConfig.maxHandlerConcurrency], clamped to `1..claimBatchSize`
     * (a batch never holds more rows than that, so extra threads cannot help), by resizing the pool through
     * [ResizeableExecutorService.threadCount]. A no-op for a queue with no handler pool -- one that does not serialize
     * per subject. Only resizes on a change, so a steady setting costs nothing.
     */
    private fun applyHandlerConcurrency(maxHandlerConcurrency: Int) {
        val pool = handlerExecutor ?: return
        val target = maxHandlerConcurrency.coerceIn(1, config.claimBatchSize)
        if (pool.threadCount != target) {
            pool.threadCount = target
        }
    }

    /**
     * Leases and dispatches one bucket's worth of work for a single poll cycle.
     *
     * Reclaim (and force-dead-letter) runs before claiming due work, so a due batch that overran
     * `claimTimeout` cannot be reclaimed and re-dispatched within the same cycle. Both leasing passes share
     * one transaction and a single [claimBatchSize][PostTransactionWorkQueueConfig.claimBatchSize] budget, so
     * a bucket never leases more than the configured maximum per cycle. Handlers run after the lease
     * transaction commits; [processClaims] decides whether the batch runs in parallel or serially and isolates
     * per-row failures.
     */
    internal fun pollBucket(bucket: Long, onPolled: () -> Unit = {}) {
        val poll = leaseBucket(bucket, config.claimBatchSize)
        if (poll.succeeded) {
            try {
                onPolled()
            } catch (e: Exception) {
                logger.warn(
                    e,
                    "Failed to record successful bucket poll",
                    CustomLogDetails.metadata("queueName" to config.queueName, "bucket" to bucket),
                )
            }
        }
        recordReclaimOutcomes(bucket, poll.reclaimedClaims.size, poll.forceDeadLettered)
        recordCoalesced(bucket, poll.coalescedCount)
        recordPickupLatency(poll.dueClaims, poll.claimedAt)
        processClaims(poll.claims)
    }

    /**
     * Backstop sweep over every bucket in the shard space, not just the owned-lease buckets [runOnce] covers, so work
     * in a bucket no lease owner currently holds still gets picked up. Meant to run on a single pod on a slow cadence
     * (see [PostTransactionWorkScavenger]): when leases are fully covered this finds little, and when a bucket is
     * orphaned -- fewer worker pods than leases overnight -- it drains it within one cadence instead of waiting for a
     * pod to acquire that lease. Reuses [pollBucket], so concurrency with an owner on the same bucket is safe (claims
     * are atomic and a subject with a live claim is skipped); at worst it does a little redundant claim work. Per-bucket
     * failures are isolated, and a shutdown interrupt stops the sweep. Claims it wins are tagged claimant = SCAVENGER
     * on [ClaimOutcome] (and on [PickupLatency] for the newly-due rows among them).
     */
    fun scavengeAllBuckets() {
        for (bucket in 0 until config.shardSpace.claimBuckets) {
            if (Thread.currentThread().isInterrupted) {
                break
            }
            try {
                pollBucket(bucket.toLong())
            } catch (e: Exception) {
                logger.warn(
                    e,
                    "Failed to scavenge bucket",
                    CustomLogDetails.metadata("queueName" to config.queueName, "bucket" to bucket),
                )
            }
        }
    }

    /**
     * Reclaims expired claims, force-dead-letters rows whose next reclaim would reach
     * [PostTransactionWorkQueueConfig.maxReclaimCycles], coalesces redundant same-subject duplicates and claims due
     * work with the remaining budget -- all in one transaction, so the whole lease is atomic and a single poll makes
     * one round trip to the store. When [PostTransactionWorkQueueConfig.subjectIsUnitOfWork] is on, claiming both
     * coalesces duplicates and serializes per subject (a subject with a live claim is not claimed again), so at most
     * one claim per subject is in flight. Reclaim
     * increments `reclaim_count` but never `attempt_count`, because losing a lease is not a handler failure. Any
     * failure rolls the lease back and skips this poll; the next cycle retries. Either way the poll is counted by
     * [Poll].
     */
    private fun leaseBucket(bucket: Long, budget: Int): BucketPollResult {
        return try {
            val result = connectionScope.execute { connection ->
                val now = clock.currentDateTime()
                // Re-optimize the hot claim/reclaim queries with the real bind values each cycle instead of letting
                // CockroachDB reuse a generic plan that can drift off the partial indexes and hold locks longer.
                store.forceCustomQueryPlan(connection)
                val reclaim = store.reclaimExpired(connection, reclaimRequest(bucket, budget, now))
                val remaining = budget - reclaim.claims.size
                // Delete redundant same-subject duplicates before claiming so they are removed from the
                // claimable set in the same transaction and never dispatched.
                val coalescedCount = if (config.subjectIsUnitOfWork) {
                    store.deleteRedundantWork(connection, config.queueName, bucket)
                } else {
                    0L
                }
                val dueClaims = if (remaining > 0) {
                    store.claimDue(connection, claimRequest(bucket, remaining, now))
                } else {
                    listOf()
                }
                BucketPollResult(
                    reclaimedClaims = reclaim.claims,
                    dueClaims = dueClaims,
                    forceDeadLettered = reclaim.forceDeadLettered,
                    coalescedCount = coalescedCount,
                    claimedAt = now,
                    succeeded = true,
                )
            }
            Poll.record(config.queueName, Poll.Result.SUCCEEDED)
            result
        } catch (e: Exception) {
            // A shutdown interrupt can surface here as InterruptedException, which clears the interrupt flag on the
            // way out. Restore it so runOnce stops leasing more buckets instead of continuing past the shutdown.
            if (e is InterruptedException) {
                Thread.currentThread().interrupt()
            }
            val failureReason = PollFailureClassifier.classify(e)
            Poll.record(config.queueName, Poll.Result.FAILED)
            PollFailure.record(config.queueName, failureReason)
            logger.warn(
                e,
                "Failed to lease work",
                CustomLogDetails.metadata(
                    "queueName" to config.queueName,
                    "bucket" to bucket,
                    "reason" to failureReason,
                ),
            )
            BucketPollResult(
                reclaimedClaims = listOf(),
                dueClaims = listOf(),
                forceDeadLettered = listOf(),
                coalescedCount = 0L,
                claimedAt = clock.currentDateTime(),
                succeeded = false,
            )
        }
    }

    /**
     * One poll cycle's leased work: [reclaimedClaims] taken over from expired leases, [dueClaims] newly claimed
     * from pending/retry-due rows, and [forceDeadLettered] rows terminated for repeated no-outcome reclaim cycles.
     * [claims] is the full set handed to the handler.
     */
    private data class BucketPollResult(
        val reclaimedClaims: List<PostTransactionWorkClaim>,
        val dueClaims: List<PostTransactionWorkClaim>,
        val forceDeadLettered: List<PostTransactionWorkKey>,
        val coalescedCount: Long,
        val claimedAt: DateTime,
        val succeeded: Boolean,
    ) {
        val claims: List<PostTransactionWorkClaim> get() = reclaimedClaims + dueClaims
    }

    /**
     * Emits pickup latency per newly-claimed due row: how long the row waited between becoming due
     * ([PostTransactionWorkClaim.nextAttemptAt]) and being claimed at [claimedAt]. Reclaimed rows are excluded --
     * their wait spans a full claim timeout and is tracked by [Reclaim] instead.
     */
    private fun recordPickupLatency(dueClaims: List<PostTransactionWorkClaim>, claimedAt: DateTime) {
        for (claim in dueClaims) {
            PickupLatency.record(
                config,
                claim.originLabel,
                claimant,
                claimedAt.millis - claim.nextAttemptAt.millis,
            )
        }
    }

    /** Emits reclaim-churn / force-dead-letter metrics and logs each forced dead-letter for operator follow-up. */
    private fun recordReclaimOutcomes(
        bucket: Long,
        reclaimedCount: Int,
        forceDeadLettered: List<PostTransactionWorkKey>,
    ) {
        Reclaim.record(config, Outcome.RECLAIMED, reclaimedCount)
        Reclaim.record(config, Outcome.FORCE_DEAD_LETTERED, forceDeadLettered.size)
        for (key in forceDeadLettered) {
            logger.warn(
                "Force dead-lettered durable work after repeated reclaim cycles without an outcome",
                CustomLogDetails.metadata(
                    "queueName" to config.queueName,
                    "bucket" to bucket,
                    "workId" to key.workId,
                    "maxReclaimCycles" to config.maxReclaimCycles,
                ),
            )
        }
    }

    /**
     * Meters and logs how many redundant same-subject rows claim-time coalescing deleted this cycle. Logged at info:
     * coalescing is normal operation for a busy subject, not something to act on.
     */
    private fun recordCoalesced(bucket: Long, coalescedCount: Long) {
        if (coalescedCount <= 0) {
            return
        }
        Coalesced.record(config, coalescedCount)
        logger.info(
            "Coalesced redundant durable work; deleted older same-subject duplicates",
            CustomLogDetails.metadata(
                "queueName" to config.queueName,
                "bucket" to bucket,
                "deletedCount" to coalescedCount,
            ),
        )
    }

    private fun reclaimRequest(bucket: Long, limit: Int, now: DateTime): PostTransactionWorkReclaimRequest {
        return PostTransactionWorkReclaimRequest(
            queueName = config.queueName,
            claimBucket = bucket,
            now = now,
            claimExpiresAt = now.plus(config.claimTimeout.toJodaDuration()),
            claimLimit = limit.toLong(),
            maxReclaimCycles = config.maxReclaimCycles,
        )
    }

    private fun claimRequest(bucket: Long, limit: Int, now: DateTime): PostTransactionWorkClaimRequest {
        return PostTransactionWorkClaimRequest(
            queueName = config.queueName,
            claimBucket = bucket,
            now = now,
            claimExpiresAt = now.plus(config.claimTimeout.toJodaDuration()),
            claimLimit = limit.toLong(),
            subjectIsUnitOfWork = config.subjectIsUnitOfWork,
        )
    }

    /**
     * Dispatches the bucket's claims to their handlers and waits for them all. When the queue serializes per subject
     * ([PostTransactionWorkQueueConfig.subjectIsUnitOfWork]) the batch runs on [handlerExecutor] -- up to the current
     * [maxHandlerConcurrency][PostTransactionWorkDynamicConfig.maxHandlerConcurrency] at once, a larger batch draining
     * as threads free up -- so a bucket costs about its slowest items rather than the sum of all of them. That is safe
     * because a subject maps to one bucket owned by one pod, and coalescing plus
     * per-subject claim serialization leave at most one claimable row per subject in a batch, so no two tasks ever
     * handle the same subject at once. A queue without that guarantee runs its batch serially, since two rows for one
     * subject could otherwise overlap and write out of order.
     *
     * Failures stay isolated per claim so one bad row never stops the others. A shutdown interrupt stops the batch and
     * leaves the remaining claims for their next owner to reclaim.
     */
    private fun processClaims(claims: List<PostTransactionWorkClaim>) {
        if (claims.isEmpty()) {
            return
        }
        val pool = handlerExecutor
        if (pool == null) {
            for (claim in claims) {
                if (Thread.currentThread().isInterrupted) {
                    return
                }
                processClaim(claim)
            }
            return
        }
        val tasks = claims.map { claim -> Callable { processClaim(claim) } }
        try {
            pool.invokeAll(tasks)
        } catch (_: InterruptedException) {
            // Shutdown interrupted the wait. Keep the flag set so runOnce stops leasing more buckets.
            Thread.currentThread().interrupt()
        }
    }

    /** Processes one claim, isolating its failure so one bad row never stops the others in a batch. */
    private fun processClaim(claim: PostTransactionWorkClaim) {
        try {
            LoggingMdc.operation(
                tracer,
                operation = HANDLE_OPERATION,
                resource = config.queueName,
                productArea = ProductAreaTagProvider.of(config.owningProductArea),
                context = buildMap<String, Any> {
                    put(TAG_QUEUE, config.queueName)
                    put(TAG_PRIORITY, config.priority.name)
                    put(TAG_BUCKET, claim.key.claimBucket)
                    put(TAG_WORK_ID, claim.key.workId.toString())
                    put(TAG_ATTEMPT, claim.attemptCount)
                    claim.subject?.let { put(TAG_SUBJECT, it) }
                    claim.origin?.let { put(TAG_ORIGIN, it) }
                },
            ) {
                processWork(claim)
            }
        } catch (e: Exception) {
            logger.warn(e, "Failed to process claimed work", claimLogContext(claim))
        }
    }

    /**
     * Shuts the handler pool down. The service closes each worker after its polling thread has stopped, so the pool is
     * normally already idle. A straggler -- or a handler still running because the poll-thread join timed out -- gets
     * [SHUTDOWN_GRACE_MILLIS] to finish its outcome write before being interrupted, so a clean shutdown does not
     * needlessly leave work to be reclaimed.
     */
    override fun close() {
        val pool = handlerExecutor ?: return
        pool.shutdown()
        try {
            if (!pool.awaitTermination(SHUTDOWN_GRACE_MILLIS, TimeUnit.MILLISECONDS)) {
                pool.shutdownNow()
            }
        } catch (e: InterruptedException) {
            // Interrupted mid-drain: stop the pool now and keep the interrupt for the caller.
            pool.shutdownNow()
            Thread.currentThread().interrupt()
        }
    }

    /**
     * Decodes the payload, invokes the handler, and writes the outcome, emitting processing-latency and
     * dead-letter metrics along the way.
     *
     * Decode failures are dead-lettered immediately -- a corrupt payload will never succeed on retry -- and do
     * not record processing latency because the handler never ran. Handler failures follow the queue's retry
     * policy; processing latency is recorded for every handler call, tagged with success so the failure rate
     * falls out of the same metric. Both kinds of failure are logged with their stack trace, since the row only
     * keeps the exception message.
     */
    private fun processWork(claim: PostTransactionWorkClaim) {
        val payload = try {
            config.payloadAdapter.decode(claim.payload.toByteArray())
        } catch (e: Exception) {
            logger.warn(e, "Dead-lettering durable work whose payload does not decode", claimLogContext(claim))
            tracer.activeSpan()?.setError(e)
            writeOutcome(claim, deadLetterForException(claim, e), DeadLetter.Reason.DECODE_FAILURE)
            return
        }

        val startMillis = clock.currentTimeMillis()
        val failure = runHandler(payload)
        if (failure is InterruptedException || Thread.currentThread().isInterrupted) {
            // A shutdown interrupted this handler. Restore the interrupt so the worker stops leasing, and leave the
            // claim for its next owner to reclaim rather than recording a failure that would burn a retry attempt or
            // dead-letter the row on deploy.
            Thread.currentThread().interrupt()
            return
        }
        ProcessingLatency.record(
            config,
            claim.originLabel,
            succeeded = failure == null,
            latencyMillis = clock.currentTimeMillis() - startMillis,
        )

        if (failure == null) {
            writeOutcome(claim, PostTransactionWorkOutcome.Succeeded(recordedAt = clock.currentDateTime()))
            return
        }

        val outcome = outcomeForHandlerFailure(claim, failure)
        logHandlerFailure(claim, outcome, failure)
        // Mark the span errored on every failed attempt -- retry or dead-letter -- with the exception as the cause.
        // The trace helper only errors a span when the block throws, but runHandler swallows handler exceptions, so
        // without this the failing attempts worth keeping get sampled out until the final dead-letter.
        tracer.activeSpan()?.setError(failure)
        val deadLetterReason = (outcome as? PostTransactionWorkOutcome.DeadLettered)?.let { DeadLetter.Reason.MAX_ATTEMPTS }
        writeOutcome(claim, outcome, deadLetterReason)
    }

    /** Logs a handler [failure] with whether [claim] will be retried or was dead-lettered by [outcome]. */
    private fun logHandlerFailure(
        claim: PostTransactionWorkClaim,
        outcome: PostTransactionWorkOutcome,
        failure: Exception,
    ) {
        val attempt = claim.attemptCount + 1
        when (outcome) {
            is PostTransactionWorkOutcome.RetryWait -> logger.warn(
                failure,
                "Durable work handler failed; retrying after backoff",
                claimLogContext(claim, mapOf("attempt" to attempt, "nextAttemptAt" to outcome.nextAttemptAt.toString())),
            )

            is PostTransactionWorkOutcome.DeadLettered -> logger.warn(
                failure,
                "Durable work handler failed on its last attempt; dead-lettering",
                claimLogContext(claim, mapOf("attempt" to attempt, "maxAttempts" to config.maxAttempts)),
            )

            is PostTransactionWorkOutcome.Succeeded -> Unit
        }
    }

    /**
     * Log metadata identifying [claim] -- queue, bucket, work id, and subject and origin when it has them -- plus
     * [details], all under [CustomLogDetails] keys, so every log about one item is found with
     * `@custom_log_details.subject:<subject>` or `@custom_log_details.workId:<workId>`.
     */
    private fun claimLogContext(
        claim: PostTransactionWorkClaim,
        details: Map<String, Any> = mapOf(),
    ): Map<String, Any> = CustomLogDetails.metadata(
        buildMap<String, Any> {
            put("queueName", config.queueName)
            put("bucket", claim.key.claimBucket)
            put("workId", claim.key.workId)
            claim.subject?.let { put("subject", it) }
            claim.origin?.let { put("origin", it) }
            putAll(details)
        },
    )

    /** Invokes the handler, returning the thrown exception on failure or null on success. */
    private fun runHandler(payload: T): Exception? {
        return try {
            config.handler.handle(payload)
            null
        } catch (e: Exception) {
            e
        }
    }

    /**
     * Writes the handler [outcome] for [claim], tolerating a lost claim.
     *
     * A concurrent reclaim can replace the claim token between handler completion and this write, so a
     * [PostTransactionWorkStaleClaimException] is expected and benign: another worker owns the row now
     * and will record its outcome. Handlers are required to be idempotent for exactly this reason -- but re-run
     * safety alone does not keep an external system (e.g. a search index) on the latest version under concurrent,
     * out-of-order writes, which is why subject-keyed queues also serialize claims per subject. The
     * lost-claim case is logged at debug, not warn, because a batch of simultaneously-reclaimed rows
     * would otherwise spam warnings and stack traces during normal crash recovery.
     *
     * Any other write failure is logged and counted rather than thrown: the claim expires and reclaim re-runs the row.
     *
     * Every claim is counted once by [ClaimOutcome]. When a success lands, it is recorded by [recordCompletion]; when
     * [deadLetterReason] is non-null and the write lands, the dead-letter is also counted by [DeadLetter]. Recording
     * after the write (not at the decision point) means a lost claim -- reclaimed by another worker between handler
     * completion and this write -- is neither double-counted nor logged as complete; the winning worker records its own
     * outcome.
     */
    private fun writeOutcome(
        claim: PostTransactionWorkClaim,
        outcome: PostTransactionWorkOutcome,
        deadLetterReason: DeadLetter.Reason? = null,
    ) {
        val result = try {
            connectionScope.execute { connection ->
                store.writeOutcome(connection, claim, outcome)
            }
            outcome.claimOutcomeResult()
        } catch (_: PostTransactionWorkStaleClaimException) {
            logger.debug({
                "Discarding handler outcome for stale claim; another worker reclaimed the row"
            }) {
                claimLogContext(claim)
            }
            ClaimOutcome.Result.CLAIM_LOST
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to record durable work outcome; the row is re-run after its claim expires",
                claimLogContext(claim),
            )
            tracer.activeSpan()?.setError(e)
            ClaimOutcome.Result.WRITE_FAILED
        }

        ClaimOutcome.record(config, claim.originLabel, claimant, result)
        if (result == ClaimOutcome.Result.SUCCEEDED) {
            recordCompletion(claim)
        }
        if (result == ClaimOutcome.Result.DEAD_LETTERED && deadLetterReason != null) {
            DeadLetter.record(config, claim.originLabel, deadLetterReason)
        }

        // Tag the handle span (see processClaim) with how the item ended. Failures are marked errored with their
        // exception where they happen -- handler, decode, or write -- so this is purely the outcome classification.
        tracer.activeSpan()?.setTag(TAG_OUTCOME, result.name.lowercase())
    }

    /**
     * Records a success that landed: its [EndToEndLatency], and one info log per item, so on-call can confirm that a
     * subject's work ran without relying on its row still being in the table.
     *
     * `publishedAt` is when the row was written. For a queue whose newest record re-derives everything the older ones
     * would have (e.g. a FULL search reindex), a completion published at or after a write means that write took effect,
     * even when coalescing deleted the record the write itself published.
     */
    private fun recordCompletion(claim: PostTransactionWorkClaim) {
        val endToEndMillis = clock.currentTimeMillis() - claim.createdAt.millis
        EndToEndLatency.record(config, claim.originLabel, endToEndMillis)
        logger.info(
            "Completed durable work",
            claimLogContext(
                claim,
                mapOf(
                    "attempt" to claim.attemptCount + 1,
                    "publishedAt" to claim.createdAt.toString(),
                    "endToEndMillis" to endToEndMillis,
                ),
            ),
        )
    }

    /** The metric tag for this claim's origin; rows published before origins were recorded report [UNKNOWN_ORIGIN]. */
    private val PostTransactionWorkClaim.originLabel: String
        get() = origin ?: UNKNOWN_ORIGIN

    private fun PostTransactionWorkOutcome.claimOutcomeResult(): ClaimOutcome.Result = when (this) {
        is PostTransactionWorkOutcome.Succeeded -> ClaimOutcome.Result.SUCCEEDED
        is PostTransactionWorkOutcome.RetryWait -> ClaimOutcome.Result.RETRY_SCHEDULED
        is PostTransactionWorkOutcome.DeadLettered -> ClaimOutcome.Result.DEAD_LETTERED
    }

    /** Builds a dead-letter outcome for a permanent failure (e.g. corrupt payload). */
    private fun deadLetterForException(
        claim: PostTransactionWorkClaim,
        e: Exception,
    ): PostTransactionWorkOutcome.DeadLettered {
        return PostTransactionWorkOutcome.DeadLettered(
            attemptCount = claim.attemptCount + 1,
            recordedAt = clock.currentDateTime(),
            lastError = PostTransactionWorkError(
                message = e.message ?: e.javaClass.name,
                type = e.javaClass.name,
            ),
        )
    }

    /** Builds a retry or dead-letter outcome depending on remaining retry budget. */
    private fun outcomeForHandlerFailure(
        claim: PostTransactionWorkClaim,
        e: Exception,
    ): PostTransactionWorkOutcome {
        val nextAttempt = claim.attemptCount + 1
        val error = PostTransactionWorkError(
            message = e.message ?: e.javaClass.name,
            type = e.javaClass.name,
        )
        if (nextAttempt >= config.maxAttempts) {
            return PostTransactionWorkOutcome.DeadLettered(
                attemptCount = nextAttempt,
                recordedAt = clock.currentDateTime(),
                lastError = error,
            )
        }
        return PostTransactionWorkOutcome.RetryWait(
            attemptCount = nextAttempt,
            nextAttemptAt = computeNextAttemptAt(nextAttempt),
            lastError = error,
        )
    }

    /** Exponential backoff: `initialBackoff * 2^(attempt-1)`, capped at `maxBackoff`. */
    private fun computeNextAttemptAt(attemptCount: Long): DateTime {
        val backoffMillis = min(
            config.initialBackoff.inWholeMilliseconds shl (attemptCount - 1).toInt().coerceAtMost(30),
            config.maxBackoff.inWholeMilliseconds,
        )
        return clock.currentDateTime().plus(backoffMillis)
    }

    private fun Duration.toJodaDuration(): org.joda.time.Duration =
        org.joda.time.Duration.millis(inWholeMilliseconds)
}
