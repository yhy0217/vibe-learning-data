package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkErrors.REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR
import com.faire.common.mapNotNullToSet
import com.faire.common.test.ResettableFake
import com.faire.core.time.Clock
import org.joda.time.DateTime
import java.sql.Connection
import java.util.UUID

private val CLAIMABLE_STATES = setOf(
    PostTransactionWorkState.PENDING,
    PostTransactionWorkState.RETRY_WAIT,
)

private val DEAD_LETTER_KEY_ORDER: Comparator<PostTransactionWorkDeadLetterKey> =
    compareBy<PostTransactionWorkDeadLetterKey> { it.createdAt }.thenBy { it.workId }

/**
 * In-memory post-transaction work store for unit tests that should not pay for a database.
 *
 * The [Connection] parameter on every method is accepted but unused -- the fake operates on an in-memory map. This
 * lets unit tests exercise the store contract without providing a real JDBC connection.
 *
 * The fake mirrors the storage contract that business logic cares about: due claims, expired reclaims, terminal-row
 * exclusion, and claim-token-guarded write-back. SQL syntax and Cockroach planner behavior still belong in focused
 * SQLDelight/database validation rather than in tests that only need durable-work semantics.
 *
 * Tie-break ordering uses Kotlin/Java UUID ordering rather than Cockroach's unsigned byte-wise UUID ordering, so tests
 * should not depend on work-id order when timestamps tie at the claim-limit boundary.
 *
 * [clock] stands in for the database's commit-time clock that stamps `created_at`/`updated_at` in the real store:
 * insert records `created_at`, and every mutation refreshes `updated_at`. It defaults to the system [Clock]; inject a
 * `TestClock` when a test needs deterministic audit timestamps.
 *
 * [writeOutcome] guards its map access so it tolerates the worker running a bucket's batch in parallel; the other
 * methods assume single-threaded use, which matches how the worker claims and reads around that fan-out.
 */
class FakePostTransactionWorkStore(
    private val clock: Clock = Clock(),
) : PostTransactionWorkStore, ResettableFake {
    private val workByKey = linkedMapOf<PostTransactionWorkKey, PostTransactionWorkItem>()

    override fun reset() {
        workByKey.clear()
        forcedCustomQueryPlan = false
    }

    /**
     * True once the worker asked for a custom query plan on the lease path. The fake has no planner, so there is
     * nothing to set -- this only records that the wiring called it, so a unit test can guard the Worker call.
     */
    var forcedCustomQueryPlan: Boolean = false
        private set

    override fun forceCustomQueryPlan(connection: Connection) {
        forcedCustomQueryPlan = true
    }

    override fun insert(connection: Connection, work: PendingPostTransactionWork): PostTransactionWorkKey {
        val key = PostTransactionWorkKey(
            claimBucket = work.claimBucket,
            queueName = work.queueName,
            workId = UUID.randomUUID(),
        )
        require(!workByKey.containsKey(key)) { "Post-transaction work already exists for key $key" }

        val now = clock.currentDateTime()
        workByKey[key] = PostTransactionWorkItem(
            key = key,
            subject = work.subject,
            origin = work.origin,
            payload = work.payload,
            state = PostTransactionWorkState.PENDING,
            attemptCount = 0L,
            reclaimCount = 0L,
            nextAttemptAt = work.nextAttemptAt,
            claimToken = null,
            claimExpiresAt = null,
            lastError = null,
            createdAt = now,
            updatedAt = now,
            reviveCount = 0L,
            lastRevivedAt = null,
        )

        return key
    }

    override fun get(connection: Connection, key: PostTransactionWorkKey): PostTransactionWorkItem? {
        return workByKey[key]
    }

    // Test-only: production never sets created_at (the database stamps it). Lets selection tests assign a
    // deterministic created_at ordering so the work_id tie-break -- which the fake and Cockroach order differently --
    // is never the deciding factor.
    fun overwriteCreatedAtForTest(key: PostTransactionWorkKey, createdAt: DateTime) {
        val work = requireNotNull(workByKey[key]) { "No post-transaction work for key $key" }
        workByKey[key] = work.copy(createdAt = createdAt)
    }

    override fun claimDue(
        connection: Connection,
        request: PostTransactionWorkClaimRequest,
    ): List<PostTransactionWorkClaim> {
        // Snapshot the subjects that already have a live claim before claiming, so rows claimed in this same batch
        // do not gate each other -- matching the SQL NOT EXISTS, which only sees pre-existing claimed rows.
        val subjectsWithLiveClaim = if (request.subjectIsUnitOfWork) {
            liveClaimSubjects(request.queueName, request.claimBucket, request.now)
        } else {
            setOf()
        }
        return sortedEligibleWork(
            queueName = request.queueName,
            claimBucket = request.claimBucket,
            comparator = compareBy<PostTransactionWorkItem> { it.nextAttemptAt }.thenBy { it.key.workId },
        ) { work ->
            val subject = work.subject
            work.state in CLAIMABLE_STATES &&
                !work.nextAttemptAt.isAfter(request.now) &&
                (subject == null || subject !in subjectsWithLiveClaim)
        }
            .take(request.claimLimit.toInt())
            .map { work -> claim(work, request.claimExpiresAt) }
    }

    private fun liveClaimSubjects(queueName: String, claimBucket: Long, now: DateTime): Set<String> {
        return workByKey.values
            .asSequence()
            .filter { work -> work.key.queueName == queueName && work.key.claimBucket == claimBucket }
            .filter { work -> work.state == PostTransactionWorkState.CLAIMED }
            .filter { work -> work.claimExpiresAt?.isAfter(now) == true }
            .mapNotNullToSet { work -> work.subject }
    }

    override fun deleteRedundantWork(connection: Connection, queueName: String, claimBucket: Long): Long {
        val activeBySubject = workByKey.values
            .filter { work -> work.key.queueName == queueName && work.key.claimBucket == claimBucket }
            .filter { work -> work.state in CLAIMABLE_STATES && work.subject != null }
            .groupBy { work -> work.subject }

        var deleted = 0L
        for ((_, rows) in activeBySubject) {
            if (rows.size <= 1) continue
            val survivor = rows.maxWith(
                compareBy<PostTransactionWorkItem> { it.createdAt }.thenBy { it.key.workId },
            )
            for (work in rows) {
                if (work.key == survivor.key) continue
                workByKey.remove(work.key)
                deleted++
            }
        }
        return deleted
    }

    override fun reclaimExpired(
        connection: Connection,
        request: PostTransactionWorkReclaimRequest,
    ): PostTransactionWorkReclaimResult {
        val expired = sortedEligibleWork(
            queueName = request.queueName,
            claimBucket = request.claimBucket,
            comparator = compareBy<PostTransactionWorkItem> { requireNotNull(it.claimExpiresAt) }.thenBy { it.key.workId },
        ) { work ->
            val claimExpiresAt = work.claimExpiresAt
            work.state == PostTransactionWorkState.CLAIMED &&
                claimExpiresAt != null &&
                !claimExpiresAt.isAfter(request.now)
        }

        // Dead-letter the reclaim that would bring reclaim_count to maxReclaimCycles, before that extra dispatch.
        // Disjoint from the reclaim set below (+1 >= vs +1 <), each independently bounded by claimLimit, matching the
        // two separate LIMITed statements the SQL store runs in one transaction.
        val forceDeadLettered = expired
            .filter { work -> work.reclaimCount + 1 >= request.maxReclaimCycles }
            .take(request.claimLimit.toInt())
        for (work in forceDeadLettered) {
            workByKey[work.key] = work.copy(
                state = PostTransactionWorkState.DEAD_LETTERED,
                claimToken = null,
                claimExpiresAt = null,
                lastError = REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR,
                updatedAt = clock.currentDateTime(),
            )
        }

        val claims = expired
            .filter { work -> work.reclaimCount + 1 < request.maxReclaimCycles }
            .take(request.claimLimit.toInt())
            .map { work -> reclaim(work, request.claimExpiresAt) }

        return PostTransactionWorkReclaimResult(
            claims = claims,
            forceDeadLettered = forceDeadLettered.map { work -> work.key },
        )
    }

    override fun writeOutcome(
        connection: Connection,
        claim: PostTransactionWorkClaim,
        outcome: PostTransactionWorkOutcome,
    ) = synchronized(workByKey) {
        val currentWork = workByKey[claim.key] ?: throw PostTransactionWorkStaleClaimException(claim)
        if (currentWork.claimToken != claim.claimToken) throw PostTransactionWorkStaleClaimException(claim)

        val now = clock.currentDateTime()
        workByKey[claim.key] = when (outcome) {
            is PostTransactionWorkOutcome.Succeeded -> currentWork.copy(
                state = PostTransactionWorkState.SUCCEEDED,
                attemptCount = claim.attemptCount,
                nextAttemptAt = outcome.recordedAt,
                claimToken = null,
                claimExpiresAt = null,
                lastError = null,
                updatedAt = now,
            )

            is PostTransactionWorkOutcome.RetryWait -> currentWork.copy(
                state = PostTransactionWorkState.RETRY_WAIT,
                attemptCount = outcome.attemptCount,
                nextAttemptAt = outcome.nextAttemptAt,
                claimToken = null,
                claimExpiresAt = null,
                lastError = outcome.lastError,
                updatedAt = now,
            )

            is PostTransactionWorkOutcome.DeadLettered -> currentWork.copy(
                state = PostTransactionWorkState.DEAD_LETTERED,
                attemptCount = outcome.attemptCount,
                nextAttemptAt = outcome.recordedAt,
                claimToken = null,
                claimExpiresAt = null,
                lastError = outcome.lastError,
                updatedAt = now,
            )
        }
    }

    override fun deadLetteredKeyBounds(
        connection: Connection,
        queueName: String,
    ): PostTransactionWorkDeadLetterBounds? {
        val keys = deadLetteredKeys(queueName)
        if (keys.isEmpty()) return null
        return PostTransactionWorkDeadLetterBounds(min = keys.first(), max = keys.last())
    }

    override fun scanDeadLetteredKeysFrom(
        connection: Connection,
        queueName: String,
        from: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
    ): List<PostTransactionWorkDeadLetterKey> {
        return pageDeadLetteredKeys(queueName, upTo, limit) { key -> DEAD_LETTER_KEY_ORDER.compare(key, from) >= 0 }
    }

    override fun scanDeadLetteredKeysAfter(
        connection: Connection,
        queueName: String,
        after: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
    ): List<PostTransactionWorkDeadLetterKey> {
        return pageDeadLetteredKeys(queueName, upTo, limit) { key -> DEAD_LETTER_KEY_ORDER.compare(key, after) > 0 }
    }

    private fun pageDeadLetteredKeys(
        queueName: String,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
        isAboveLowerBound: (PostTransactionWorkDeadLetterKey) -> Boolean,
    ): List<PostTransactionWorkDeadLetterKey> {
        return deadLetteredKeys(queueName)
            .asSequence()
            .filter(isAboveLowerBound)
            .filter { key -> DEAD_LETTER_KEY_ORDER.compare(key, upTo) <= 0 }
            .take(limit.toInt())
            .toList()
    }

    override fun reEnqueueDeadLetteredInRange(
        connection: Connection,
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
        now: DateTime,
    ): Long {
        val revived = workByKey.values
            .asSequence()
            .filter { work -> work.state == PostTransactionWorkState.DEAD_LETTERED }
            .filter { work -> work.key.queueName == queueName }
            .filter { work ->
                val key = work.deadLetterKey()
                DEAD_LETTER_KEY_ORDER.compare(key, startKey) >= 0 && DEAD_LETTER_KEY_ORDER.compare(key, endKey) <= 0
            }
            .toList()
        for (work in revived) {
            workByKey[work.key] = work.copy(
                state = PostTransactionWorkState.PENDING,
                attemptCount = 0L,
                reclaimCount = 0L,
                reviveCount = work.reviveCount + 1,
                lastRevivedAt = now,
                nextAttemptAt = now,
                claimToken = null,
                claimExpiresAt = null,
                updatedAt = clock.currentDateTime(),
            )
        }
        return revived.size.toLong()
    }

    override fun countDeadLetteredInRange(
        connection: Connection,
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
    ): Long {
        return workByKey.values.count { work ->
            if (work.state != PostTransactionWorkState.DEAD_LETTERED || work.key.queueName != queueName) {
                return@count false
            }
            val key = work.deadLetterKey()
            DEAD_LETTER_KEY_ORDER.compare(key, startKey) >= 0 && DEAD_LETTER_KEY_ORDER.compare(key, endKey) <= 0
        }.toLong()
    }

    override fun countDeadLettered(connection: Connection, queueName: String): Long {
        return workByKey.values.count { work ->
            work.state == PostTransactionWorkState.DEAD_LETTERED && work.key.queueName == queueName
        }.toLong()
    }

    override fun backlog(connection: Connection, queueName: String, now: DateTime): PostTransactionWorkBacklog {
        val queueWork = workByKey.values.filter { work -> work.key.queueName == queueName }
        val (due, backoff) = queueWork
            .filter { work -> work.state in CLAIMABLE_STATES }
            .partition { work -> !work.nextAttemptAt.isAfter(now) }
        val (inFlight, claimExpired) = queueWork
            .filter { work -> work.state == PostTransactionWorkState.CLAIMED }
            .partition { work -> work.claimExpiresAt?.isAfter(now) == true }
        return PostTransactionWorkBacklog(
            due = due.size.toLong(),
            retryBackoff = backoff.size.toLong(),
            inFlight = inFlight.size.toLong(),
            claimExpired = claimExpired.size.toLong(),
            deadLettered = queueWork.count { work -> work.state == PostTransactionWorkState.DEAD_LETTERED }.toLong(),
            oldestDueAt = due.minByOrNull { work -> work.nextAttemptAt.millis }?.nextAttemptAt,
        )
    }

    private fun deadLetteredKeys(queueName: String): List<PostTransactionWorkDeadLetterKey> {
        return workByKey.values
            .asSequence()
            .filter { work -> work.state == PostTransactionWorkState.DEAD_LETTERED }
            .filter { work -> work.key.queueName == queueName }
            .map { work -> work.deadLetterKey() }
            .sortedWith(DEAD_LETTER_KEY_ORDER)
            .toList()
    }

    private fun PostTransactionWorkItem.deadLetterKey(): PostTransactionWorkDeadLetterKey {
        return PostTransactionWorkDeadLetterKey(createdAt = createdAt, workId = key.workId)
    }

    private fun sortedEligibleWork(
        queueName: String,
        claimBucket: Long,
        comparator: Comparator<PostTransactionWorkItem>,
        isEligible: (PostTransactionWorkItem) -> Boolean,
    ): List<PostTransactionWorkItem> {
        return workByKey.values
            .asSequence()
            .filter { work -> work.key.queueName == queueName }
            .filter { work -> work.key.claimBucket == claimBucket }
            .filter(isEligible)
            .sortedWith(comparator)
            .toList()
    }

    private fun reclaim(
        work: PostTransactionWorkItem,
        claimExpiresAt: DateTime,
    ): PostTransactionWorkClaim {
        val claimToken = UUID.randomUUID()
        workByKey[work.key] = work.copy(
            state = PostTransactionWorkState.CLAIMED,
            claimToken = claimToken,
            claimExpiresAt = claimExpiresAt,
            reclaimCount = work.reclaimCount + 1,
            updatedAt = clock.currentDateTime(),
        )

        return PostTransactionWorkClaim(
            key = work.key,
            subject = work.subject,
            origin = work.origin,
            payload = work.payload,
            claimToken = claimToken,
            claimExpiresAt = claimExpiresAt,
            attemptCount = work.attemptCount,
            nextAttemptAt = work.nextAttemptAt,
            createdAt = work.createdAt,
        )
    }

    private fun claim(
        work: PostTransactionWorkItem,
        claimExpiresAt: DateTime,
    ): PostTransactionWorkClaim {
        val claimToken = UUID.randomUUID()
        val claimedWork = work.copy(
            state = PostTransactionWorkState.CLAIMED,
            claimToken = claimToken,
            claimExpiresAt = claimExpiresAt,
            updatedAt = clock.currentDateTime(),
        )
        workByKey[work.key] = claimedWork

        return PostTransactionWorkClaim(
            key = work.key,
            subject = work.subject,
            origin = work.origin,
            payload = work.payload,
            claimToken = claimToken,
            claimExpiresAt = claimExpiresAt,
            attemptCount = work.attemptCount,
            nextAttemptAt = work.nextAttemptAt,
            createdAt = work.createdAt,
        )
    }
}
