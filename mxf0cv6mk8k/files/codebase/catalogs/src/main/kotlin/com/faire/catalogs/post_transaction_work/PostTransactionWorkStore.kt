@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime
import java.sql.Connection
import java.util.UUID

/**
 * Low-level storage API for durable post-transaction work, operating directly on a JDBC [Connection].
 *
 * Every method takes an explicit [Connection] so callers control which transaction the operation runs in. The store
 * does not open, commit, or roll back transactions -- that responsibility belongs to the caller.
 *
 * The caller-facing lifecycle is: enqueue a [PendingPostTransactionWork], keep the returned [PostTransactionWorkKey]
 * for lookup/debugging, let workers poll with a [PostTransactionWorkClaimRequest], process each
 * [PostTransactionWorkClaim], and finish by writing a [PostTransactionWorkOutcome]. [PostTransactionWorkItem] exposes
 * the current persisted state for inspection, while [PostTransactionWorkPayload] and [PostTransactionWorkError] carry
 * handler input and failure context.
 *
 * The store gives callers two important guarantees: workers only claim committed work, and outcome writes are fenced by
 * the claim token on [PostTransactionWorkClaim] so an expired or stale worker cannot overwrite a newer lease.
 *
 * Higher-level code like the publisher accepts a Faire [WriteSession][com.faire.persistence.WriteSession] and extracts
 * the [Connection] before calling this store.
 */
interface PostTransactionWorkStore {
    /**
     * Pins the active transaction to CockroachDB custom (per-execution) query plans by issuing
     * `SET LOCAL plan_cache_mode = 'force_custom_plan'` on [connection].
     *
     * The hot claim and reclaim queries are highly parameter-sensitive: the subject-serialization branch
     * (`:subjectIsUnitOfWork = 0 OR NOT EXISTS (...)`) and the `next_attempt_at <= :now ORDER BY ... LIMIT` ordered
     * index scan only pick the right partial index once the real bind values are known. Under the default `auto`
     * plan-cache mode CockroachDB can reuse a generic plan that drifts off those partial indexes, holding row locks
     * longer and feeding the claim-query contention that shows up as pickup latency under load. Forcing a custom plan
     * re-optimizes each execution with the actual parameters.
     *
     * `SET LOCAL` is scoped to the current transaction, so the pooled connection is left untouched for the next
     * borrower. Call this as the first statement in the lease transaction, before [reclaimExpired]/[claimDue]. This is
     * a CockroachDB-only knob; non-Cockroach stores (the in-memory fake) ignore it.
     *
     * @param connection JDBC connection for the active transaction.
     */
    fun forceCustomQueryPlan(connection: Connection)

    /**
     * Inserts [work] as pending durable work using the provided [connection].
     *
     * Call this inside the same transaction as the business write that makes the work valid.
     *
     * @param connection JDBC connection for the active transaction.
     * @param work enqueue request containing the queue/bucket partition, optional subject, immutable payload snapshot,
     *   first [PendingPostTransactionWork.nextAttemptAt], and caller-supplied or generated work id.
     * @return stable key for later reads and assertions. Worker visibility still depends on the surrounding transaction
     *   committing successfully.
     */
    fun insert(connection: Connection, work: PendingPostTransactionWork): PostTransactionWorkKey

    /**
     * Reads one persisted durable-work row by its full [key] without mutating ownership or lifecycle state.
     *
     * @param connection JDBC connection for the active transaction.
     * @param key exact queue/bucket/work-id identity returned by [insert] or carried by a claim.
     * @return the current stored row, including claim ownership and last error details, or null when no row exists.
     */
    fun get(connection: Connection, key: PostTransactionWorkKey): PostTransactionWorkItem?

    /**
     * Returns due work that this worker may process now for one queue/bucket polling attempt.
     *
     * Call from a short transaction that commits before processing the returned claims.
     *
     * When [PostTransactionWorkClaimRequest.subjectIsUnitOfWork] is set, a due row is not claimed while its subject
     * already has a live (claimed, unexpired) row, so at most one claim per subject is in flight at a time. Rows with
     * no subject are never gated. This bounds concurrent same-subject processing during the lease-rebalance /
     * claim-expiry window; it does not replace handler idempotency, which reclaim still relies on.
     *
     * @param connection JDBC connection for the active transaction.
     * @param request queue/bucket partition, current time cutoff, claim expiry, maximum batch size, and whether to
     *   serialize claims per subject.
     * @return leased claims selected from the oldest due work up to the requested limit; empty when no due work is
     *   available. Returned row order is not part of the contract. Each claim must be completed with [writeOutcome].
     */
    fun claimDue(connection: Connection, request: PostTransactionWorkClaimRequest): List<PostTransactionWorkClaim>

    /**
     * Coalesces duplicate work for a subject within one queue/bucket: deletes every active (pending or retry-wait) row
     * when a strictly-newer active row for the same subject exists, so only the latest survives to be claimed. Rows
     * with no subject are never coalesced. Losers are deleted rather than parked in a terminal state, so the table
     * retains only unfinished work (plus dead-letters); the deleted count is the caller's to log and meter.
     *
     * Only queues whose same-subject records are interchangeable (idempotent, latest-subsumes-older -- e.g. a FULL
     * search reindex that reads current state) may use this, via
     * [PostTransactionWorkQueueConfig.subjectIsUnitOfWork]. Call inside the same transaction as, and before, [claimDue]
     * so a deleted row is removed from the claimable set atomically.
     *
     * @param connection JDBC connection for the active transaction.
     * @param queueName queue whose bucket is being coalesced.
     * @param claimBucket bucket to coalesce; matches the bucket claimed in the same cycle.
     * @return the number of redundant rows deleted this call.
     */
    fun deleteRedundantWork(connection: Connection, queueName: String, claimBucket: Long): Long

    /**
     * Takes over expired claims whose previous owner did not finish in time, and force-dead-letters any that have
     * cycled through reclaim too many times without recording an outcome.
     *
     * Both effects run on the provided [connection], so they commit together: a row whose next reclaim would bring its
     * `reclaim_count` to [PostTransactionWorkReclaimRequest.maxReclaimCycles] is dead-lettered instead of re-dispatched,
     * in the same transaction that would otherwise re-lease it. This is the only place the no-outcome loop can be
     * broken, because the failures that drive it (worker killed mid-handle, outcome write never committing) never reach
     * [writeOutcome].
     *
     * Call from a short transaction that commits before processing the returned replacement claims.
     *
     * @param connection JDBC connection for the active transaction.
     * @param request queue/bucket partition, time cutoff, replacement claim expiry, batch size, and the per-queue
     *   reclaim-cycle threshold.
     * @return the replacement claims to process and the keys force-dead-lettered this cycle. Replacement claims are
     *   selected from the oldest expired claims up to the limit; returned row order is not part of the contract.
     *   Reclaiming increments `reclaim_count` but never `attempt_count`, so losing a lease is not charged as a handler
     *   attempt.
     */
    fun reclaimExpired(connection: Connection, request: PostTransactionWorkReclaimRequest): PostTransactionWorkReclaimResult

    /**
     * Records the handler [outcome] for a leased [claim] if that claim still owns the work.
     *
     * Call from a short transaction after handler processing completes outside the transaction.
     *
     * @param connection JDBC connection for the active transaction.
     * @param claim lease returned by [claimDue] or [reclaimExpired], including the ownership token to guard write-back.
     * @param outcome handler result that determines terminal success, retry timing, or dead-letter state.
     * @throws PostTransactionWorkStaleClaimException when the claim no longer owns the work or the row is missing. The
     *   caller should treat its handler result as stale and avoid additional side effects for that row.
     */
    fun writeOutcome(
        connection: Connection,
        claim: PostTransactionWorkClaim,
        outcome: PostTransactionWorkOutcome,
    )

    /**
     * Returns the smallest and largest dead-letter [PostTransactionWorkDeadLetterKey] for [queueName] -- the inclusive
     * (createdAt, workId) range one healer partition spans -- or null when the queue has no dead-lettered rows.
     *
     * The range is a point-in-time snapshot: a healer captures the max once and pages up to it, so a row that
     * dead-letters after the run starts sorts past that max and is healed on the next (idempotent) pass, not this one.
     *
     * @param connection JDBC connection for the active transaction.
     * @param queueName queue whose dead-letter key range to bound.
     */
    fun deadLetteredKeyBounds(connection: Connection, queueName: String): PostTransactionWorkDeadLetterBounds?

    /**
     * Reads the first keyset page of a [queueName] dead-letter range ordered by (createdAt, workId): from and including
     * [from], up to and including [upTo], at most [limit] keys. Read-only -- it backs batch enumeration and never
     * mutates rows. Continue paging with [scanDeadLetteredKeysAfter].
     *
     * @param connection JDBC connection for the active transaction.
     * @param queueName queue to scan.
     * @param from inclusive lower-bound key (a healer partition's low end).
     * @param upTo inclusive upper-bound key (a healer partition's high end).
     * @param limit maximum keys to return.
     * @return up to [limit] dead-letter keys in ascending order; empty when none are in the range.
     */
    fun scanDeadLetteredKeysFrom(
        connection: Connection,
        queueName: String,
        from: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
    ): List<PostTransactionWorkDeadLetterKey>

    /**
     * Reads the next keyset page of a [queueName] dead-letter range ordered by (createdAt, workId): strictly after the
     * [after] cursor, up to and including [upTo], at most [limit] keys. The cursor is the last key of a page that
     * started at the range's low end, so the range's lower bound carries over. Read-only.
     *
     * @param connection JDBC connection for the active transaction.
     * @param queueName queue to scan.
     * @param after exclusive cursor: the last key already returned.
     * @param upTo inclusive upper-bound key (a healer partition's high end).
     * @param limit maximum keys to return.
     * @return up to [limit] dead-letter keys in ascending order; empty when none remain in the range.
     */
    fun scanDeadLetteredKeysAfter(
        connection: Connection,
        queueName: String,
        after: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
    ): List<PostTransactionWorkDeadLetterKey>

    /**
     * Re-enqueues [queueName]'s dead-lettered rows whose (createdAt, workId) key falls in the inclusive range
     * [[startKey], [endKey]], resetting each to a clean pending state so the normal worker re-drives it.
     *
     * Each matched row is reset to a fresh retry budget -- state back to pending, [PostTransactionWorkItem.attemptCount]
     * and [PostTransactionWorkItem.reclaimCount] to 0, next attempt at [now] so it is immediately due, and claim
     * ownership cleared -- while [PostTransactionWorkItem.reviveCount] is incremented and
     * [PostTransactionWorkItem.lastRevivedAt] is stamped with [now]. The prior [PostTransactionWorkError] is left
     * intact. Only dead-lettered rows are touched, so a row an earlier batch already re-enqueued is a no-op.
     *
     * @param connection JDBC connection for the active transaction.
     * @param queueName queue whose dead-letters to re-enqueue.
     * @param startKey inclusive low end of the key range to reset.
     * @param endKey inclusive high end of the key range to reset.
     * @param now instant stamped as each row's next attempt and last-revived time.
     * @return the number of rows re-enqueued; 0 when no dead-lettered row fell in the range.
     */
    fun reEnqueueDeadLetteredInRange(
        connection: Connection,
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
        now: DateTime,
    ): Long

    /**
     * Counts [queueName]'s dead-lettered rows whose (createdAt, workId) key falls in the inclusive range
     * [[startKey], [endKey]] -- the read-only mirror of [reEnqueueDeadLetteredInRange] a dry-run batch uses to report
     * how many rows it would re-enqueue.
     *
     * @param connection JDBC connection for the active transaction.
     * @param queueName queue whose dead-letters to count.
     * @param startKey inclusive low end of the key range.
     * @param endKey inclusive high end of the key range.
     * @return the number of dead-lettered rows in the range.
     */
    fun countDeadLetteredInRange(
        connection: Connection,
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
    ): Long

    /**
     * Counts [queueName]'s dead-lettered rows -- a healer partition's estimated size. Every dead-letter read is scoped
     * to one queue so it is served by the queue-prefixed dead-letter index; a multi-queue heal iterates the queues the
     * service registers.
     *
     * @param connection JDBC connection for the active transaction.
     * @param queueName queue whose dead-letters to count.
     * @return the number of dead-lettered rows in the queue.
     */
    fun countDeadLettered(connection: Connection, queueName: String): Long

    /**
     * Reads a point-in-time [PostTransactionWorkBacklog] of [queueName]'s unfinished work at [now], for operational
     * metrics. Every count is scoped to one queue and served by a queue-prefixed partial index, so the read's cost
     * tracks that queue's unfinished work and never touches succeeded rows.
     *
     * @param connection JDBC connection for the active transaction.
     * @param queueName queue to summarize.
     * @param now instant that separates due from not-yet-due work and live from expired claims.
     */
    fun backlog(connection: Connection, queueName: String, now: DateTime): PostTransactionWorkBacklog
}

/**
 * Point-in-time snapshot of one queue's unfinished work by lifecycle stage. Succeeded rows are not counted.
 *
 * @property due pending or retry-wait rows whose next attempt is due: work waiting for a worker.
 * @property retryBackoff pending or retry-wait rows not yet due: failed work sitting out its retry backoff.
 * @property inFlight claimed rows with a live lease: a handler is running them.
 * @property claimExpired claimed rows whose lease expired without an outcome: abandoned by a worker that died or
 *   overran, waiting to be reclaimed.
 * @property deadLettered dead-lettered rows, waiting for an operator or the re-enqueue backfill.
 * @property oldestDueAt when the longest-waiting due row became due; null when nothing is due.
 */
data class PostTransactionWorkBacklog(
    val due: Long,
    val retryBackoff: Long,
    val inFlight: Long,
    val claimExpired: Long,
    val deadLettered: Long,
    val oldestDueAt: DateTime?,
)

/**
 * Ordering key for dead-lettered rows: (createdAt, workId). Stable across re-enqueue -- neither field is changed by a
 * reset -- so a keyset scan iterates a queue's dead-letters deterministically and a healer can resume from a cursor.
 */
data class PostTransactionWorkDeadLetterKey(
    val createdAt: DateTime,
    val workId: UUID,
)

/** Inclusive min/max [PostTransactionWorkDeadLetterKey] range of one queue's dead-letters (a healer partition's span). */
data class PostTransactionWorkDeadLetterBounds(
    val min: PostTransactionWorkDeadLetterKey,
    val max: PostTransactionWorkDeadLetterKey,
)

/** Raised when an outcome cannot be recorded because the worker's claim no longer owns the durable work row. */
class PostTransactionWorkStaleClaimException(
    val claim: PostTransactionWorkClaim,
) : IllegalStateException("Post-transaction work claim is stale or missing for key ${claim.key}")

/** Immutable payload wrapper so storage results compare by bytes and callers cannot mutate stored snapshots. */
class PostTransactionWorkPayload private constructor(
    private val bytes: ByteArray,
) {
    val size: Int
        get() = bytes.size

    fun toByteArray(): ByteArray {
        return bytes.copyOf()
    }

    override fun equals(other: Any?): Boolean {
        return other is PostTransactionWorkPayload && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        return bytes.contentHashCode()
    }

    override fun toString(): String {
        return "PostTransactionWorkPayload(size=$size)"
    }

    companion object {
        fun of(bytes: ByteArray): PostTransactionWorkPayload {
            return PostTransactionWorkPayload(bytes.copyOf())
        }
    }
}

/**
 * Work intent written in the same transaction as the business state that makes the work valid.
 *
 * [origin] is the publisher's [PostTransactionWorkOrigin.label]: why the work was published.
 */
data class PendingPostTransactionWork(
    val claimBucket: Long,
    val queueName: String,
    val subject: String?,
    val payload: PostTransactionWorkPayload,
    val nextAttemptAt: DateTime,
    val origin: String,
)

/**
 * Claim window and batch size for one queue/bucket polling attempt.
 *
 * @param subjectIsUnitOfWork when true, a due row is skipped while its subject already has a live (claimed, unexpired)
 *   row, so at most one claim per subject is in flight at a time -- the claim-time half of the subject-coalescing
 *   policy that keeps same-subject work a single serialized unit. Enable only for subject-keyed queues (the same
 *   queues that set [PostTransactionWorkQueueConfig.subjectIsUnitOfWork]).
 */
data class PostTransactionWorkClaimRequest(
    val queueName: String,
    val claimBucket: Long,
    val now: DateTime,
    val claimExpiresAt: DateTime,
    val claimLimit: Long,
    val subjectIsUnitOfWork: Boolean = false,
)

/**
 * Inputs for one reclaim pass over a queue/bucket partition.
 *
 * Mirrors [PostTransactionWorkClaimRequest] but adds [maxReclaimCycles]: the reclaim that would bring a row's
 * `reclaim_count` to this value force-dead-letters it instead of re-leasing, so a no-outcome row is re-dispatched at
 * most `maxReclaimCycles - 1` times. Kept separate from the claim request so each operation's contract carries only
 * the fields it uses.
 *
 * @param maxReclaimCycles per-queue reclaim-cycle threshold; the reclaim that would bring a row's `reclaim_count` to
 *   this value force-dead-letters it at reclaim time instead of re-dispatching.
 */
data class PostTransactionWorkReclaimRequest(
    val queueName: String,
    val claimBucket: Long,
    val now: DateTime,
    val claimExpiresAt: DateTime,
    val claimLimit: Long,
    val maxReclaimCycles: Int,
)

/**
 * Result of one reclaim pass: the [claims] to process this cycle and the [forceDeadLettered] keys that were dead-lettered
 * instead of re-dispatched for repeated no-outcome cycling. Force-dead-lettered rows are terminal and are not returned as
 * claims.
 */
data class PostTransactionWorkReclaimResult(
    val claims: List<PostTransactionWorkClaim>,
    val forceDeadLettered: List<PostTransactionWorkKey>,
)

/**
 * Full persisted row used for inspection, assertions, and operator-facing state transitions.
 *
 * [createdAt] is stamped once when the row is inserted and never changes, so it stays a reliable enqueue time even
 * after the row reaches a terminal state. [updatedAt] is refreshed by every lifecycle write (claim, reclaim,
 * force-dead-letter, and outcome), so `updatedAt - createdAt` on a terminal row is the end-to-end time the work spent
 * in the table. Both are database-maintained (`DEFAULT CURRENT_TIMESTAMP` and `updated_at = CURRENT_TIMESTAMP`), so
 * they reflect the server's commit-time clock rather than any caller-supplied time.
 *
 * [reviveCount] counts how many times the healer has re-enqueued this row from dead-letter (never reset by re-enqueue),
 * and [lastRevivedAt] is when it last did (null if never), so a revived row stays visible even though re-enqueue resets
 * [attemptCount] and [reclaimCount] to 0.
 *
 * [origin] is the label the row was published with; null for rows written before origins were recorded.
 */
data class PostTransactionWorkItem(
    val key: PostTransactionWorkKey,
    val subject: String?,
    val origin: String?,
    val payload: PostTransactionWorkPayload,
    val state: PostTransactionWorkState,
    val attemptCount: Long,
    val reclaimCount: Long,
    val nextAttemptAt: DateTime,
    val claimToken: UUID?,
    val claimExpiresAt: DateTime?,
    val lastError: PostTransactionWorkError?,
    val createdAt: DateTime,
    val updatedAt: DateTime,
    val reviveCount: Long,
    val lastRevivedAt: DateTime?,
)

/**
 * Structured failure details stored in post_transaction_work.last_error as JSONB for retry and dead-letter analysis.
 */
data class PostTransactionWorkError(
    val message: String,
    val type: String? = null,
)

/** Internal error constants stamped on durable-work rows by store-level lifecycle transitions. */
internal object PostTransactionWorkErrors {
    /**
     * [PostTransactionWorkError] stamped on a row force-dead-lettered for repeated reclaim cycles without a recorded
     * outcome. The distinct [PostTransactionWorkError.type] lets operators tell this apart from a retry-exhaustion
     * dead-letter, whose error carries the failing handler's exception type.
     */
    val REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR: PostTransactionWorkError = PostTransactionWorkError(
        message = "Force dead-lettered after repeated reclaim cycles without a recorded outcome",
        type = "PostTransactionWorkRepeatedReclaimWithoutOutcome",
    )
}

/**
 * Leased work returned to a worker; [claimToken] must be presented when writing the handler outcome.
 *
 * [nextAttemptAt] is the time the row became due before this claim (unchanged by claiming), so the worker can
 * measure pickup latency as `claimedAt - nextAttemptAt`. [createdAt] is when the row was published, so the worker can
 * measure end-to-end latency as `completedAt - createdAt`. [origin] tags the claim's metrics; null for rows written
 * before origins were recorded.
 */
data class PostTransactionWorkClaim(
    val key: PostTransactionWorkKey,
    val subject: String?,
    val origin: String?,
    val payload: PostTransactionWorkPayload,
    val claimToken: UUID,
    val claimExpiresAt: DateTime,
    val attemptCount: Long,
    val nextAttemptAt: DateTime,
    val createdAt: DateTime,
)

/** Handler result that advances the durable row to terminal success, retry wait, or dead-letter state. */
sealed interface PostTransactionWorkOutcome {
    data class Succeeded(
        val recordedAt: DateTime,
    ) : PostTransactionWorkOutcome

    data class RetryWait(
        val attemptCount: Long,
        val nextAttemptAt: DateTime,
        val lastError: PostTransactionWorkError,
    ) : PostTransactionWorkOutcome

    data class DeadLettered(
        val attemptCount: Long,
        val recordedAt: DateTime,
        val lastError: PostTransactionWorkError,
    ) : PostTransactionWorkOutcome
}

enum class PostTransactionWorkState {
    PENDING,
    CLAIMED,
    RETRY_WAIT,
    SUCCEEDED,
    DEAD_LETTERED,
}
