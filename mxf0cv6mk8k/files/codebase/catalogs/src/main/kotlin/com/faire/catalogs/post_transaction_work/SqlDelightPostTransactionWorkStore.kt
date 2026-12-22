package com.faire.catalogs.post_transaction_work

import app.cash.sqldelight.Query
import app.cash.sqldelight.driver.jdbc.JdbcDriver
import com.faire.catalogs.post_transaction_work.PostTransactionWorkErrors.REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR
import com.faire.catalogs.post_transaction_work.persistence.PostTransactionWorkDatabase
import com.faire.catalogs.posttransactionwork.PostTransactionWorkQueries
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import java.sql.Connection
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/**
 * Creates a [PostTransactionWorkStore] for direct use without Guice injection.
 *
 * The store implementation is internal, so this factory is the public construction surface for
 * tests and other callers that construct the store explicitly rather than through a Guice module.
 */
fun createPostTransactionWorkStore(): PostTransactionWorkStore =
    SqlDelightPostTransactionWorkStore(Gson())

// CockroachDB session knob: re-optimize each statement in this transaction with the real bind values instead of
// reusing a cached generic plan. SET LOCAL keeps it scoped to the current transaction, so pooled connections stay clean.
private const val FORCE_CUSTOM_PLAN_STATEMENT = "SET LOCAL plan_cache_mode = 'force_custom_plan'"

@Singleton
internal class SqlDelightPostTransactionWorkStore @Inject constructor(
    private val gson: Gson,
) : PostTransactionWorkStore {
    override fun forceCustomQueryPlan(connection: Connection) {
        connection.createStatement().use { statement ->
            statement.execute(FORCE_CUSTOM_PLAN_STATEMENT)
        }
    }

    override fun insert(connection: Connection, work: PendingPostTransactionWork): PostTransactionWorkKey {
        val workId = queriesFor(connection).insertWork(
            claimBucket = work.claimBucket,
            queueName = work.queueName,
            subject = work.subject,
            origin = work.origin,
            payload = work.payload.toByteArray(),
            nextAttemptAt = work.nextAttemptAt.toOffsetDateTime(),
        ).executeAsOne()

        return PostTransactionWorkKey(
            claimBucket = work.claimBucket,
            queueName = work.queueName,
            workId = workId,
        )
    }

    override fun get(connection: Connection, key: PostTransactionWorkKey): PostTransactionWorkItem? {
        return queriesFor(connection).getWork(
            claimBucket = key.claimBucket,
            queueName = key.queueName,
            workId = key.workId,
            mapper = ::toPostTransactionWorkItem,
        ).executeAsOneOrNull()
    }

    override fun claimDue(
        connection: Connection,
        request: PostTransactionWorkClaimRequest,
    ): List<PostTransactionWorkClaim> {
        return queriesFor(connection).claimDueWork(
            claimExpiresAt = request.claimExpiresAt.toOffsetDateTime(),
            queueName = request.queueName,
            claimBucket = request.claimBucket,
            now = request.now.toOffsetDateTime(),
            // The SQLDelight CockroachDB dialect has no boolean bind param, so the toggle is an integer 0/1.
            subjectIsUnitOfWork = if (request.subjectIsUnitOfWork) 1L else 0L,
            claimLimit = request.claimLimit,
            mapper = ::toPostTransactionWorkClaim,
        ).executeAsList()
    }

    override fun deleteRedundantWork(connection: Connection, queueName: String, claimBucket: Long): Long {
        return queriesFor(connection).deleteRedundantWork(
            queueName = queueName,
            claimBucket = claimBucket,
        ).value
    }

    override fun reclaimExpired(
        connection: Connection,
        request: PostTransactionWorkReclaimRequest,
    ): PostTransactionWorkReclaimResult {
        val queries = queriesFor(connection)
        // Force-dead-letter before re-leasing, on the same connection, so a row that has exhausted its
        // reclaim budget is removed from circulation in the same transaction that would re-dispatch it.
        val forceDeadLettered = queries.forceDeadLetterExhaustedReclaims(
            lastError = gson.toJson(REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR),
            queueName = request.queueName,
            claimBucket = request.claimBucket,
            now = request.now.toOffsetDateTime(),
            maxReclaimCycles = request.maxReclaimCycles.toLong(),
            claimLimit = request.claimLimit,
            mapper = ::toPostTransactionWorkKey,
        ).executeAsList()
        val claims = queries.reclaimExpiredWork(
            claimExpiresAt = request.claimExpiresAt.toOffsetDateTime(),
            queueName = request.queueName,
            claimBucket = request.claimBucket,
            now = request.now.toOffsetDateTime(),
            maxReclaimCycles = request.maxReclaimCycles.toLong(),
            claimLimit = request.claimLimit,
            mapper = ::toPostTransactionWorkClaim,
        ).executeAsList()
        return PostTransactionWorkReclaimResult(claims = claims, forceDeadLettered = forceDeadLettered)
    }

    override fun writeOutcome(
        connection: Connection,
        claim: PostTransactionWorkClaim,
        outcome: PostTransactionWorkOutcome,
    ) {
        val write = outcome.toWriteValues(currentAttemptCount = claim.attemptCount)
        val updatedRows = queriesFor(connection).writeOutcome(
            state = write.state.toDatabaseValue(),
            attemptCount = write.attemptCount,
            nextAttemptAt = write.nextAttemptAt.toOffsetDateTime(),
            lastError = write.lastError?.let(gson::toJson),
            claimBucket = claim.key.claimBucket,
            queueName = claim.key.queueName,
            workId = claim.key.workId,
            claimToken = claim.claimToken,
        )

        if (updatedRows.value != 1L) {
            throw PostTransactionWorkStaleClaimException(claim)
        }
    }

    override fun deadLetteredKeyBounds(
        connection: Connection,
        queueName: String,
    ): PostTransactionWorkDeadLetterBounds? {
        val queries = queriesFor(connection)
        val min = queries.deadLetteredFirstKey(queueName = queueName, mapper = ::toDeadLetterKey).executeAsOneOrNull()
            ?: return null
        val max = queries.deadLetteredLastKey(queueName = queueName, mapper = ::toDeadLetterKey).executeAsOne()
        return PostTransactionWorkDeadLetterBounds(min = min, max = max)
    }

    override fun scanDeadLetteredKeysFrom(
        connection: Connection,
        queueName: String,
        from: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
    ): List<PostTransactionWorkDeadLetterKey> {
        return queriesFor(connection).scanDeadLetteredKeysFrom(
            queueName = queueName,
            fromCreatedAt = from.createdAt.toOffsetDateTime(),
            fromWorkId = from.workId,
            upToCreatedAt = upTo.createdAt.toOffsetDateTime(),
            upToWorkId = upTo.workId,
            limit = limit,
            mapper = ::toDeadLetterKey,
        ).executeAsList()
    }

    override fun scanDeadLetteredKeysAfter(
        connection: Connection,
        queueName: String,
        after: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
    ): List<PostTransactionWorkDeadLetterKey> {
        return queriesFor(connection).scanDeadLetteredKeysAfter(
            queueName = queueName,
            afterCreatedAt = after.createdAt.toOffsetDateTime(),
            afterWorkId = after.workId,
            upToCreatedAt = upTo.createdAt.toOffsetDateTime(),
            upToWorkId = upTo.workId,
            limit = limit,
            mapper = ::toDeadLetterKey,
        ).executeAsList()
    }

    override fun reEnqueueDeadLetteredInRange(
        connection: Connection,
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
        now: DateTime,
    ): Long {
        return queriesFor(connection).reEnqueueDeadLetteredInRange(
            now = now.toOffsetDateTime(),
            queueName = queueName,
            startCreatedAt = startKey.createdAt.toOffsetDateTime(),
            startWorkId = startKey.workId,
            endCreatedAt = endKey.createdAt.toOffsetDateTime(),
            endWorkId = endKey.workId,
        ).value
    }

    override fun countDeadLetteredInRange(
        connection: Connection,
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
    ): Long {
        return queriesFor(connection).countDeadLetteredInRange(
            queueName = queueName,
            startCreatedAt = startKey.createdAt.toOffsetDateTime(),
            startWorkId = startKey.workId,
            endCreatedAt = endKey.createdAt.toOffsetDateTime(),
            endWorkId = endKey.workId,
        ).executeAsOne()
    }

    override fun countDeadLettered(connection: Connection, queueName: String): Long {
        return queriesFor(connection).countDeadLetteredForQueue(queueName = queueName).executeAsOne()
    }

    override fun backlog(connection: Connection, queueName: String, now: DateTime): PostTransactionWorkBacklog {
        val queries = queriesFor(connection)
        val nowAt = now.toOffsetDateTime()
        val active = queries.activeBacklog(queueName = queueName, now = nowAt).executeAsOne()
        val claimed = queries.claimedBacklog(queueName = queueName, now = nowAt).executeAsOne()
        return PostTransactionWorkBacklog(
            due = active.due,
            retryBackoff = active.retry_backoff,
            inFlight = claimed.in_flight,
            claimExpired = claimed.claim_expired,
            deadLettered = queries.countDeadLetteredForQueue(queueName = queueName).executeAsOne(),
            oldestDueAt = active.earliest_next_attempt_at?.toDateTime()?.takeUnless { it.isAfter(now) },
        )
    }

    private fun toDeadLetterKey(createdAt: OffsetDateTime, workId: UUID): PostTransactionWorkDeadLetterKey {
        return PostTransactionWorkDeadLetterKey(createdAt = createdAt.toDateTime(), workId = workId)
    }

    private fun queriesFor(connection: Connection): PostTransactionWorkQueries =
        PostTransactionWorkDatabase(driverFor(connection)).postTransactionWorkQueries

    private fun PostTransactionWorkOutcome.toWriteValues(currentAttemptCount: Long): WriteOutcomeValues {
        return when (this) {
            is PostTransactionWorkOutcome.Succeeded -> WriteOutcomeValues(
                state = PostTransactionWorkState.SUCCEEDED,
                attemptCount = currentAttemptCount,
                nextAttemptAt = recordedAt,
                lastError = null,
            )

            is PostTransactionWorkOutcome.RetryWait -> WriteOutcomeValues(
                state = PostTransactionWorkState.RETRY_WAIT,
                attemptCount = attemptCount,
                nextAttemptAt = nextAttemptAt,
                lastError = lastError,
            )

            is PostTransactionWorkOutcome.DeadLettered -> WriteOutcomeValues(
                state = PostTransactionWorkState.DEAD_LETTERED,
                attemptCount = attemptCount,
                nextAttemptAt = recordedAt,
                lastError = lastError,
            )
        }
    }

    private data class WriteOutcomeValues(
        val state: PostTransactionWorkState,
        val attemptCount: Long,
        val nextAttemptAt: DateTime,
        val lastError: PostTransactionWorkError?,
    )

    private fun toPostTransactionWorkItem(
        claimBucket: Long,
        queueName: String,
        workId: UUID,
        subject: String?,
        origin: String?,
        payload: ByteArray,
        state: String,
        attemptCount: Long,
        reclaimCount: Long,
        nextAttemptAt: OffsetDateTime,
        claimToken: UUID?,
        claimExpiresAtIsNull: Boolean,
        claimExpiresAt: OffsetDateTime,
        lastError: String?,
        createdAt: OffsetDateTime,
        updatedAt: OffsetDateTime,
        reviveCount: Long,
        lastRevivedAtIsNull: Boolean,
        lastRevivedAt: OffsetDateTime,
    ): PostTransactionWorkItem {
        return PostTransactionWorkItem(
            key = PostTransactionWorkKey(
                claimBucket = claimBucket,
                queueName = queueName,
                workId = workId,
            ),
            subject = subject,
            origin = origin,
            payload = PostTransactionWorkPayload.of(payload),
            state = postTransactionWorkStateFromDatabaseValue(state),
            attemptCount = attemptCount,
            reclaimCount = reclaimCount,
            nextAttemptAt = nextAttemptAt.toDateTime(),
            claimToken = claimToken,
            claimExpiresAt = if (claimExpiresAtIsNull) null else claimExpiresAt.toDateTime(),
            lastError = lastError?.let { gson.fromJson(it, PostTransactionWorkError::class.java) },
            createdAt = createdAt.toDateTime(),
            updatedAt = updatedAt.toDateTime(),
            reviveCount = reviveCount,
            lastRevivedAt = if (lastRevivedAtIsNull) null else lastRevivedAt.toDateTime(),
        )
    }

    private fun PostTransactionWorkState.toDatabaseValue(): String {
        return when (this) {
            PostTransactionWorkState.PENDING -> "pending"
            PostTransactionWorkState.CLAIMED -> "claimed"
            PostTransactionWorkState.RETRY_WAIT -> "retry_wait"
            PostTransactionWorkState.SUCCEEDED -> "succeeded"
            PostTransactionWorkState.DEAD_LETTERED -> "dead_lettered"
        }
    }

    private fun postTransactionWorkStateFromDatabaseValue(value: String): PostTransactionWorkState {
        return when (value) {
            "pending" -> PostTransactionWorkState.PENDING
            "claimed" -> PostTransactionWorkState.CLAIMED
            "retry_wait" -> PostTransactionWorkState.RETRY_WAIT
            "succeeded" -> PostTransactionWorkState.SUCCEEDED
            "dead_lettered" -> PostTransactionWorkState.DEAD_LETTERED
            else -> throw IllegalArgumentException("Unknown post_transaction_work state: $value")
        }
    }

    private fun toPostTransactionWorkKey(
        claimBucket: Long,
        queueName: String,
        workId: UUID,
    ): PostTransactionWorkKey {
        return PostTransactionWorkKey(
            claimBucket = claimBucket,
            queueName = queueName,
            workId = workId,
        )
    }

    private fun toPostTransactionWorkClaim(
        claimBucket: Long,
        queueName: String,
        workId: UUID,
        subject: String?,
        origin: String?,
        payload: ByteArray,
        claimToken: UUID?,
        claimExpiresAt: OffsetDateTime?,
        attemptCount: Long,
        nextAttemptAt: OffsetDateTime,
        createdAt: OffsetDateTime,
    ): PostTransactionWorkClaim {
        return PostTransactionWorkClaim(
            key = PostTransactionWorkKey(
                claimBucket = claimBucket,
                queueName = queueName,
                workId = workId,
            ),
            subject = subject,
            origin = origin,
            payload = PostTransactionWorkPayload.of(payload),
            claimToken = claimToken
                ?: throw IllegalStateException("Claimed post_transaction_work row returned without claim_token"),
            claimExpiresAt = claimExpiresAt
                ?.toDateTime()
                ?: throw IllegalStateException("Claimed post_transaction_work row returned without claim_expires_at"),
            attemptCount = attemptCount,
            nextAttemptAt = nextAttemptAt.toDateTime(),
            createdAt = createdAt.toDateTime(),
        )
    }

    private fun DateTime.toOffsetDateTime(): OffsetDateTime =
        OffsetDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneOffset.UTC)

    private fun OffsetDateTime.toDateTime(): DateTime =
        DateTime(toInstant().toEpochMilli(), DateTimeZone.UTC)

    /**
     * Wraps a caller-provided JDBC [Connection] into SQLDelight's [JdbcDriver] so the store can
     * create a per-call `PostTransactionWorkDatabase(driverFor(connection))` without holding connection state.
     *
     * This is the explicit-connection variant of the ambient-transaction pattern used elsewhere in
     * the repo (see [SqlDelightJdbcDriverFactory][com.faire.core.sqldelight.SqlDelightJdbcDriverFactory]
     * and the inline anonymous driver in appdash). The progression is the same anonymous [JdbcDriver]
     * shape -- only the connection source differs:
     *
     * - [getConnection] returns the caller's connection directly instead of looking it up from a
     *   thread-local [Transactor][com.faire.persistence.Transactor]. This is the only method that
     *   matters for query execution.
     * - [closeConnection] is a no-op because the caller owns the connection lifecycle.
     * - Listener methods ([addListener], [removeListener], [notifyListeners]) are no-ops because the
     *   driver is ephemeral per store call and SQLDelight's query invalidation/caching system is not
     *   used.
     */
    private fun driverFor(connection: Connection): JdbcDriver {
        return object : JdbcDriver() {
            override fun getConnection(): Connection = connection
            override fun closeConnection(connection: Connection): Unit = Unit
            override fun addListener(vararg queryKeys: String, listener: Query.Listener): Unit = Unit
            override fun notifyListeners(vararg queryKeys: String): Unit = Unit
            override fun removeListener(vararg queryKeys: String, listener: Query.Listener): Unit = Unit
        }
    }
}
