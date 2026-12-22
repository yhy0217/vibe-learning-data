@file:TagProductArea(ProductArea.COCKROACH_DB)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.squareup.wire.Message
import com.squareup.wire.ProtoAdapter
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Per-queue configuration for durable post-transaction work.
 *
 * Each queue name in a service maps to one config that binds the shared worker runtime to a
 * specific payload proto and service-owned handler. This holds the static shard space and retry
 * policy for the queue; runtime-tunable values live in [PostTransactionWorkDynamicConfig], supplied
 * through [dynamicConfigProvider].
 *
 * @param queueName logical identifier for the work stream. Used as the routing key in the
 *   `post_transaction_work` table, in lease pool domain names, and in operator-facing metrics
 *   and debugging. Must be unique within a service.
 * @param payloadAdapter Wire [ProtoAdapter] used by the worker runtime to deserialize claimed
 *   `payload` bytes into [T] before invoking the [handler]. Also a compatibility contract:
 *   payload evolution should remain backward-compatible because mixed-version publishers and
 *   workers can briefly coexist during deploys.
 * @param handler service-owned handler invoked once per claimed work item with the deserialized
 *   payload. Must be idempotent — the same payload may be delivered more than once after claim
 *   expiry or reclaim. Idempotence keeps a redelivery safe to re-run, but does not by itself keep an
 *   external system on the latest version under concurrent, out-of-order writes; subject-keyed queues use
 *   [subjectIsUnitOfWork] to coalesce and serialize per subject for that.
 * @param owningProductArea the team that owns this queue. Tags the queue's alertable metrics and handler logs so
 *   tickets and pages route to the owner. Queues built from a [PostTransactionWorkQueueDefinition] take it from the
 *   `@TagProductArea` on the definition object.
 * @param dynamicConfigProvider supplies the queue's [PostTransactionWorkDynamicConfig] (the lease
 *   count and handler concurrency), read once at startup to size the lease pool and once per poll
 *   cycle so both can scale at runtime — typically setting-backed. A runtime change is applied only when valid; the
 *   lease count must stay within `1..shardSpace.claimBuckets`, otherwise the current size is kept. An invalid
 *   value at startup fails fast.
 * @param claimTimeout how long a claimed row is owned before it becomes eligible for reclaim.
 *   Choose short enough for fast recovery from worker loss, long enough for the handler to
 *   finish under normal load.
 * @param maxAttempts total handler attempts before a failing row transitions to `dead_lettered`.
 *   Reclaim (lease expiry without handler completion) does not consume attempt budget.
 * @param maxReclaimCycles the reclaim cycle at which a still-stuck row is force-dead-lettered instead of
 *   re-dispatched: when a reclaim would bring `reclaim_count` to `maxReclaimCycles` the row is dead-lettered
 *   before that re-dispatch, so reclaim re-dispatches a row at most `maxReclaimCycles - 1` times. Must be at
 *   least 2, so a single reclaim-after-crash always gets a recovery pass before any dead-letter. This bounds
 *   the claim -> handle -> (no outcome) -> expire -> reclaim loop that `maxAttempts` cannot catch, because
 *   that loop never reaches the outcome path. `reclaim_count` is a lifetime count that is not reset on
 *   success, so a task that can never finish inside `claimTimeout` eventually dead-letters rather than
 *   cycling forever.
 * @param initialBackoff delay before the first retry after a handler failure. Subsequent retries
 *   use exponential backoff: `min(initialBackoff * 2^(attempt-1), maxBackoff)`.
 * @param maxBackoff upper bound on retry backoff.
 * @param shardSpace physical partitioning of the queue's rows across claim buckets -- set-once schema,
 *   not a tuning knob. See [PostTransactionWorkShardSpace]. Scale throughput through the lease count,
 *   not by resizing it.
 * @param claimBatchSize maximum number of rows claimed per bucket per poll cycle. Does not change
 *   the handler contract, which remains one work item at a time — this is an efficiency knob
 *   for the claim query.
 * @param pollInterval target interval between poll-cycle starts. The worker sleeps only the part of
 *   this interval a cycle did not already spend working, so the cycle period is
 *   `max(cycleDuration, pollInterval)` rather than `cycleDuration + pollInterval`; a cycle that
 *   overruns the interval starts the next one immediately. While cycles finish within the interval,
 *   each queries every owned bucket once, so `ownedBuckets * pollInterval⁻¹` is the steady-state
 *   query rate per queue per pod. The default (5 s) keeps query volume low for large bucket spaces;
 *   shorten it for latency-sensitive queues with fewer buckets.
 * @param subjectIsUnitOfWork when true, the queue treats the subject as the unit of work, enabling two claim-safety
 *   behaviors for subject-keyed rows: (1) coalescing -- each poll deletes redundant active (pending/retry-wait) rows
 *   for a subject before claiming, keeping only the newest; and (2) per-subject claim serialization -- a subject with
 *   a live (claimed, unexpired) row is not claimed again, so at most one claim per subject is in flight. Together they
 *   bound redundant and concurrent same-subject processing. Enable this only when a queue's same-subject records are
 *   interchangeable -- the handler is idempotent and the newest re-derives everything the older ones would have (e.g.
 *   a FULL search reindex that reads current state). A queue whose records carry distinct, non-subsuming work must
 *   leave this off, or coalescing will drop real work. Off by default.
 * @param priority how urgently the queue's failures and delays need attention; tags its alertable metrics so monitors
 *   apply the matching job-parity rules. Defaults to [PostTransactionWorkPriority.NORMAL].
 */
data class PostTransactionWorkQueueConfig<T : Message<T, *>>(
    val queueName: String,
    val payloadAdapter: ProtoAdapter<T>,
    val handler: PostTransactionWorkHandler<T>,
    val owningProductArea: ProductArea,
    val dynamicConfigProvider: () -> PostTransactionWorkDynamicConfig,
    val claimTimeout: Duration = DEFAULT_CLAIM_TIMEOUT,
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    val maxReclaimCycles: Int = DEFAULT_MAX_RECLAIM_CYCLES,
    val initialBackoff: Duration = DEFAULT_INITIAL_BACKOFF,
    val maxBackoff: Duration = DEFAULT_MAX_BACKOFF,
    val shardSpace: PostTransactionWorkShardSpace = PostTransactionWorkShardSpace(),
    val claimBatchSize: Int = DEFAULT_CLAIM_BATCH_SIZE,
    val pollInterval: Duration = DEFAULT_POLL_INTERVAL,
    val subjectIsUnitOfWork: Boolean = false,
    val priority: PostTransactionWorkPriority = PostTransactionWorkPriority.DEFAULT,
) {
    init {
        require(queueName.isNotBlank()) { "queueName must not be blank" }
        require(claimBatchSize > 0) { "claimBatchSize must be positive, got $claimBatchSize" }
        require(claimTimeout.isPositive()) { "claimTimeout must be positive, got $claimTimeout" }
        require(maxAttempts > 0) { "maxAttempts must be positive, got $maxAttempts" }
        require(maxReclaimCycles > 1) {
            "maxReclaimCycles must be at least 2 so a single reclaim-after-crash still recovers, got $maxReclaimCycles"
        }
        require(initialBackoff.isPositive()) { "initialBackoff must be positive, got $initialBackoff" }
        require(maxBackoff.isPositive()) { "maxBackoff must be positive, got $maxBackoff" }
        require(maxBackoff >= initialBackoff) {
            "maxBackoff ($maxBackoff) must be >= initialBackoff ($initialBackoff)"
        }
        require(pollInterval.isPositive()) { "pollInterval must be positive, got $pollInterval" }
    }

    companion object {
        const val DEFAULT_CLAIM_BATCH_SIZE = 10
        val DEFAULT_CLAIM_TIMEOUT: Duration = 2.minutes
        const val DEFAULT_MAX_ATTEMPTS = 8
        const val DEFAULT_MAX_RECLAIM_CYCLES = 5
        val DEFAULT_INITIAL_BACKOFF: Duration = 10.seconds
        val DEFAULT_MAX_BACKOFF: Duration = 15.minutes
        val DEFAULT_POLL_INTERVAL: Duration = 5.seconds
    }
}
