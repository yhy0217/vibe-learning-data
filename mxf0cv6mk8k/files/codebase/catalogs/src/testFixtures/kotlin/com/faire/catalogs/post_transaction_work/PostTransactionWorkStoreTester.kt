package com.faire.catalogs.post_transaction_work

import com.squareup.wire.Message
import com.squareup.wire.ProtoAdapter
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.SoftAssertions
import org.assertj.core.api.SoftAssertions.assertSoftly
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.assertThrows
import java.lang.reflect.Proxy
import java.sql.Connection
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/**
 * Test fixture for writing post-transaction work tests in the vocabulary of the durable-work lifecycle.
 *
 * The store takes an explicit [Connection] on every method. This tester manages the connection so test code stays
 * focused on durable-work semantics rather than JDBC plumbing:
 *
 * - For unit tests with [FakePostTransactionWorkStore], use the default constructor. The fake ignores the connection,
 *   and the tester supplies an unused placeholder.
 * - For component tests with the real SQLDelight store, pass a [withConnection] scope that runs a block with a live
 *   JDBC connection from the test's transactor (e.g.,
 *   `{ block -> transactor.callPrimary { session -> session.doWork { block(it) } } }`).
 *
 * The scope-based approach is necessary because Hibernate closes the JDBC connection when the transactor block
 * returns. A simple `() -> Connection` provider would return a stale connection.
 *
 * Claim assertions are split by contract so callers do not need to remember database details:
 * - [assertSelectedClaimKeys] proves which rows were selected by claim/reclaim predicates and limits, ignoring returned
 *   order because Cockroach does not guarantee `UPDATE ... RETURNING` order.
 * - [assertReturnedClaimKeys] proves the exact order returned by the store and should only be used when returned order is
 *   the behavior under test, or when the expected batch is empty or a single row.
 *
 * [connectionScope] is public so a component under test can share the tester's scope over the same store.
 */
class PostTransactionWorkStoreTester(
    private val store: PostTransactionWorkStore = FakePostTransactionWorkStore(),
    val connectionScope: ConnectionScope = object : ConnectionScope {
        override fun <T> execute(block: (Connection) -> T): T = block(UNUSED_CONNECTION)
    },
) {
    private fun <T> withConnection(block: (Connection) -> T): T = connectionScope.execute(block)

    /**
     * Forces custom query plans and reads `plan_cache_mode` back inside the same transaction, so a component test can
     * prove [PostTransactionWorkStore.forceCustomQueryPlan] takes effect against real CockroachDB. Only meaningful for
     * the SQLDelight backend; the fake has no planner and never touches the connection.
     */
    fun readPlanCacheModeAfterForcingCustomPlan(): String {
        return withConnection { connection ->
            store.forceCustomQueryPlan(connection)
            connection.createStatement().use { statement ->
                statement.executeQuery("SHOW plan_cache_mode").use { resultSet ->
                    check(resultSet.next()) { "SHOW plan_cache_mode returned no rows" }
                    resultSet.getString(1)
                }
            }
        }
    }

    fun insertPending(
        queueName: String = uniqueQueueName(),
        claimBucket: Long = DEFAULT_CLAIM_BUCKET,
        subject: String? = DEFAULT_SUBJECT,
        payload: PostTransactionWorkPayload = payload(DEFAULT_PAYLOAD),
        nextAttemptAt: DateTime = DEFAULT_NOW,
        origin: PostTransactionWorkOrigin = TestPostTransactionWorkOrigin.TEST,
    ): PostTransactionWorkKey {
        return withConnection { connection ->
            store.insert(
                connection,
                PendingPostTransactionWork(
                    claimBucket = claimBucket,
                    queueName = queueName,
                    subject = subject,
                    payload = payload,
                    nextAttemptAt = nextAttemptAt,
                    origin = origin.label,
                ),
            )
        }
    }

    /**
     * Seeds a dead-lettered row through the real lifecycle: insert, claim with an already-expired lease, optionally
     * reclaim [reclaimCount] times, then write a DeadLettered outcome. Each call claims its whole bucket, so seed
     * several rows of one queue into distinct [claimBucket]s. [createdAt] is overwritten when a test needs
     * deterministic oldest-first ordering.
     */
    fun insertDeadLettered(
        queueName: String,
        claimBucket: Long = DEFAULT_CLAIM_BUCKET,
        attemptCount: Long = 1,
        reclaimCount: Long = 0,
        lastError: PostTransactionWorkError = DEFAULT_DEAD_LETTER_ERROR,
        createdAt: DateTime? = null,
    ): PostTransactionWorkKey {
        val expiredAt = DEFAULT_NOW.minusMinutes(1)
        val key = insertPending(
            queueName = queueName,
            claimBucket = claimBucket,
            subject = null,
            nextAttemptAt = expiredAt,
        )
        var claim = claimDue(
            queueName = queueName,
            claimBucket = claimBucket,
            claimExpiresAt = expiredAt,
        ).single()
        repeat(reclaimCount.toInt()) {
            claim = reclaimExpired(
                queueName = queueName,
                claimBucket = claimBucket,
                claimExpiresAt = expiredAt,
            ).claims.single()
        }
        writeOutcome(
            claim = claim,
            outcome = PostTransactionWorkOutcome.DeadLettered(
                attemptCount = attemptCount,
                recordedAt = DEFAULT_NOW,
                lastError = lastError,
            ),
        )
        if (createdAt != null) {
            overwriteCreatedAt(key, createdAt)
        }
        return key
    }

    fun claimDue(
        queueName: String,
        claimBucket: Long = DEFAULT_CLAIM_BUCKET,
        now: DateTime = DEFAULT_NOW,
        claimExpiresAt: DateTime = DEFAULT_CLAIM_EXPIRES_AT,
        claimLimit: Long = DEFAULT_CLAIM_LIMIT,
        subjectIsUnitOfWork: Boolean = false,
    ): List<PostTransactionWorkClaim> {
        return withConnection { connection ->
            store.claimDue(
                connection,
                PostTransactionWorkClaimRequest(
                    queueName = queueName,
                    claimBucket = claimBucket,
                    now = now,
                    claimExpiresAt = claimExpiresAt,
                    claimLimit = claimLimit,
                    subjectIsUnitOfWork = subjectIsUnitOfWork,
                ),
            )
        }
    }

    fun deleteRedundantWork(
        queueName: String,
        claimBucket: Long = DEFAULT_CLAIM_BUCKET,
    ): Long {
        return withConnection { connection ->
            store.deleteRedundantWork(connection, queueName, claimBucket)
        }
    }

    fun reclaimExpired(
        queueName: String,
        claimBucket: Long = DEFAULT_CLAIM_BUCKET,
        now: DateTime = DEFAULT_NOW,
        claimExpiresAt: DateTime = DEFAULT_CLAIM_EXPIRES_AT,
        claimLimit: Long = DEFAULT_CLAIM_LIMIT,
        maxReclaimCycles: Int = DEFAULT_MAX_RECLAIM_CYCLES,
    ): PostTransactionWorkReclaimResult {
        return withConnection { connection ->
            store.reclaimExpired(
                connection,
                PostTransactionWorkReclaimRequest(
                    queueName = queueName,
                    claimBucket = claimBucket,
                    now = now,
                    claimExpiresAt = claimExpiresAt,
                    claimLimit = claimLimit,
                    maxReclaimCycles = maxReclaimCycles,
                ),
            )
        }
    }

    fun deadLetteredKeyBounds(queueName: String): PostTransactionWorkDeadLetterBounds? {
        return withConnection { connection -> store.deadLetteredKeyBounds(connection, queueName) }
    }

    fun scanDeadLetteredKeysFrom(
        queueName: String,
        from: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long = DEFAULT_CLAIM_LIMIT,
    ): List<PostTransactionWorkDeadLetterKey> {
        return withConnection { connection -> store.scanDeadLetteredKeysFrom(connection, queueName, from, upTo, limit) }
    }

    fun scanDeadLetteredKeysAfter(
        queueName: String,
        after: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long = DEFAULT_CLAIM_LIMIT,
    ): List<PostTransactionWorkDeadLetterKey> {
        return withConnection { connection -> store.scanDeadLetteredKeysAfter(connection, queueName, after, upTo, limit) }
    }

    fun reEnqueueDeadLetteredInRange(
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
        now: DateTime = DEFAULT_NOW,
    ): Long {
        return withConnection { connection ->
            store.reEnqueueDeadLetteredInRange(connection, queueName, startKey, endKey, now)
        }
    }

    /** Re-enqueues a queue's entire dead-letter range in one call, mirroring a full-partition heal. Returns 0 if none. */
    fun reEnqueueAllDeadLettered(queueName: String, now: DateTime = DEFAULT_NOW): Long {
        val bounds = deadLetteredKeyBounds(queueName) ?: return 0L
        return reEnqueueDeadLetteredInRange(queueName, bounds.min, bounds.max, now)
    }

    fun countDeadLetteredInRange(
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
    ): Long {
        return withConnection { connection -> store.countDeadLetteredInRange(connection, queueName, startKey, endKey) }
    }

    fun countDeadLettered(queueName: String): Long {
        return withConnection { connection -> store.countDeadLettered(connection, queueName) }
    }

    fun backlog(queueName: String, now: DateTime = DEFAULT_NOW): PostTransactionWorkBacklog {
        return withConnection { connection -> store.backlog(connection, queueName, now) }
    }

    fun get(key: PostTransactionWorkKey): PostTransactionWorkItem? {
        return withConnection { connection -> store.get(connection, key) }
    }

    /**
     * Overwrites the database-authoritative created_at for a row. Production never sets created_at; this exists so
     * selection tests can pin a deterministic newest row with distinct timestamps instead of racing
     * CURRENT_TIMESTAMP and the work_id tie-break, which the fake (Java UUID order) and Cockroach (byte-wise order)
     * resolve differently.
     */
    fun overwriteCreatedAt(key: PostTransactionWorkKey, createdAt: DateTime) {
        val backingStore = store
        if (backingStore is FakePostTransactionWorkStore) {
            backingStore.overwriteCreatedAtForTest(key, createdAt)
            return
        }
        withConnection { connection ->
            connection.prepareStatement(
                "UPDATE post_transaction_work SET created_at = ? " +
                    "WHERE claim_bucket = ? AND queue_name = ? AND work_id = ?",
            ).use { statement ->
                statement.setObject(1, OffsetDateTime.ofInstant(Instant.ofEpochMilli(createdAt.millis), ZoneOffset.UTC))
                statement.setLong(2, key.claimBucket)
                statement.setString(3, key.queueName)
                statement.setObject(4, key.workId)
                statement.executeUpdate()
            }
        }
    }

    fun requireWork(
        key: PostTransactionWorkKey,
        reason: String = "Expected post-transaction work to exist",
    ): PostTransactionWorkItem {
        val actualWork = get(key)
        assertThat(actualWork)
            .describedAs("$reason. Expected key=$key to exist, actual work=$actualWork")
            .isNotNull()
        return actualWork!!
    }

    fun writeOutcome(
        claim: PostTransactionWorkClaim,
        outcome: PostTransactionWorkOutcome,
    ) {
        withConnection { connection -> store.writeOutcome(connection, claim, outcome) }
    }

    fun assertStaleOutcomeRejected(
        claim: PostTransactionWorkClaim,
        outcome: PostTransactionWorkOutcome,
    ) {
        val exception = assertThrows<PostTransactionWorkStaleClaimException> {
            writeOutcome(claim = claim, outcome = outcome)
        }

        assertSoftly { softly ->
            softly.assertThat(exception.claim)
                .describedAs("Stale write-back should report the rejected claim. Expected claim=$claim")
                .isEqualTo(claim)
            softly.assertThat(exception)
                .describedAs("Stale write-back should explain which work key lost ownership")
                .hasMessage("Post-transaction work claim is stale or missing for key ${claim.key}")
        }
    }

    fun assertReturnedClaimKeys(
        reason: String,
        actualClaims: List<PostTransactionWorkClaim>,
        expectedKeys: List<PostTransactionWorkKey>,
    ) {
        val actualKeys = actualClaims.map { it.key }
        assertThat(actualKeys)
            .describedAs("$reason. Expected returned claim keys=$expectedKeys, actual returned claim keys=$actualKeys")
            .isEqualTo(expectedKeys)
    }

    fun assertSelectedClaimKeys(
        reason: String,
        actualClaims: List<PostTransactionWorkClaim>,
        expectedKeys: List<PostTransactionWorkKey>,
    ) {
        val actualKeys = actualClaims.map { it.key }
        assertThat(actualKeys)
            .describedAs(
                "$reason. Expected selected claim keys=$expectedKeys, actual returned claim keys=$actualKeys",
            )
            .containsExactlyInAnyOrderElementsOf(expectedKeys)
    }

    fun assertForceDeadLettered(
        reason: String,
        forceDeadLettered: List<PostTransactionWorkKey>,
        expectedKeys: List<PostTransactionWorkKey>,
    ) {
        assertThat(forceDeadLettered)
            .describedAs("$reason. Expected force-dead-lettered keys=$expectedKeys, actual=$forceDeadLettered")
            .containsExactlyInAnyOrderElementsOf(expectedKeys)
    }

    fun assertWork(
        key: PostTransactionWorkKey,
        reason: String = "Work assertions",
        block: WorkAssertionScope.() -> Unit,
    ) {
        val work = requireWork(key, reason)
        assertSoftly { softly ->
            WorkAssertionScope(work, softly).block()
        }
    }

    fun assertWorkState(
        reason: String,
        key: PostTransactionWorkKey,
        expectedState: PostTransactionWorkState,
    ) {
        val actualWork = requireWork(key, reason)
        assertThat(actualWork.state)
            .describedAs("$reason. Expected state=$expectedState, actual work=$actualWork")
            .isEqualTo(expectedState)
    }

    fun assertSucceeded(key: PostTransactionWorkKey) {
        val actualWork = requireWork(key, "Succeeded work should be readable")
        assertSoftly { softly ->
            softly.assertThat(actualWork.state)
                .describedAs("Succeeded work should become terminal. Actual work=$actualWork")
                .isEqualTo(PostTransactionWorkState.SUCCEEDED)
            softly.assertThat(actualWork.claimToken)
                .describedAs("Succeeded work should clear claim ownership. Actual work=$actualWork")
                .isNull()
            softly.assertThat(actualWork.claimExpiresAt)
                .describedAs("Succeeded work should clear claim expiry. Actual work=$actualWork")
                .isNull()
            softly.assertThat(actualWork.lastError)
                .describedAs("Succeeded work should clear retry/dead-letter error details. Actual work=$actualWork")
                .isNull()
        }
    }

    fun assertRetryWait(
        key: PostTransactionWorkKey,
        expectedAttemptCount: Long,
        expectedNextAttemptAt: DateTime,
        expectedLastError: PostTransactionWorkError,
    ) {
        val actualWork = requireWork(key, "Retry-wait work should be readable")
        assertSoftly { softly ->
            softly.assertThat(actualWork.state)
                .describedAs("Retry outcome should persist RETRY_WAIT state. Actual work=$actualWork")
                .isEqualTo(PostTransactionWorkState.RETRY_WAIT)
            softly.assertThat(actualWork.attemptCount)
                .describedAs("Retry outcome should persist attempt count. Actual work=$actualWork")
                .isEqualTo(expectedAttemptCount)
            softly.assertThat(actualWork.nextAttemptAt)
                .describedAs("Retry outcome should persist next attempt. Actual work=$actualWork")
                .isEqualTo(expectedNextAttemptAt)
            softly.assertThat(actualWork.lastError)
                .describedAs("Retry outcome should preserve structured error details. Actual work=$actualWork")
                .isEqualTo(expectedLastError)
            softly.assertThat(actualWork.claimToken)
                .describedAs("Retry outcome should release claim ownership. Actual work=$actualWork")
                .isNull()
        }
    }

    fun assertReclaimedClaim(
        reason: String,
        actualClaim: PostTransactionWorkClaim,
        expectedKey: PostTransactionWorkKey,
        previousClaim: PostTransactionWorkClaim,
        expectedClaimExpiresAt: DateTime,
        expectedAttemptCount: Long,
    ) {
        assertSoftly { softly ->
            softly.assertThat(actualClaim.key)
                .describedAs("$reason. Expected key=$expectedKey, actual claim=$actualClaim")
                .isEqualTo(expectedKey)
            softly.assertThat(actualClaim.claimToken)
                .describedAs("$reason. Reclaim should replace ownership. Actual claim=$actualClaim")
                .isNotEqualTo(previousClaim.claimToken)
            softly.assertThat(actualClaim.claimExpiresAt)
                .describedAs("$reason. Reclaim should install the new expiry. Actual claim=$actualClaim")
                .isEqualTo(expectedClaimExpiresAt)
            softly.assertThat(actualClaim.attemptCount)
                .describedAs("$reason. Reclaim should not consume retry budget. Actual claim=$actualClaim")
                .isEqualTo(expectedAttemptCount)
            softly.assertThat(actualClaim.createdAt)
                .describedAs("$reason. Reclaim should carry the row's original created_at. Actual claim=$actualClaim")
                .isEqualTo(previousClaim.createdAt)
        }
    }

    fun assertPayloadText(
        key: PostTransactionWorkKey,
        expectedText: String,
    ) {
        val actualWork = requireWork(key, "Payload work should be readable")
        val actualText = String(actualWork.payload.toByteArray())
        assertThat(actualText)
            .describedAs(
                "Payload should snapshot bytes on input and output. " +
                    "Expected text=$expectedText, actual text=$actualText",
            )
            .isEqualTo(expectedText)
    }

    fun <M : Message<M, *>> decodePayload(
        key: PostTransactionWorkKey,
        adapter: ProtoAdapter<M>,
    ): M {
        val work = requireWork(key, "Payload work should be readable for proto decoding")
        return adapter.decode(work.payload.toByteArray())
    }

    fun <M : Message<M, *>> assertPayloadProto(
        key: PostTransactionWorkKey,
        expected: M,
    ) {
        val work = requireWork(key, "Payload work should be readable for proto assertion")
        val actual = expected.adapter.decode(work.payload.toByteArray())
        assertThat(actual)
            .describedAs(
                "Payload should round-trip through proto encoding. " +
                    "Expected=$expected, actual=$actual",
            )
            .isEqualTo(expected)
    }

    class WorkAssertionScope internal constructor(
        private val work: PostTransactionWorkItem,
        private val softly: SoftAssertions,
    ) {
        fun hasQueueName(expected: String) {
            softly.assertThat(work.key.queueName)
                .describedAs("Expected queueName=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun hasSubject(expected: String) {
            softly.assertThat(work.subject)
                .describedAs("Expected subject=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun hasNoSubject() {
            softly.assertThat(work.subject)
                .describedAs("Expected no subject. Actual work=$work")
                .isNull()
        }

        fun hasOrigin(expected: PostTransactionWorkOrigin) {
            softly.assertThat(work.origin)
                .describedAs("Expected origin=${expected.label}. Actual work=$work")
                .isEqualTo(expected.label)
        }

        fun hasState(expected: PostTransactionWorkState) {
            softly.assertThat(work.state)
                .describedAs("Expected state=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun hasAttemptCount(expected: Long) {
            softly.assertThat(work.attemptCount)
                .describedAs("Expected attemptCount=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun hasReclaimCount(expected: Long) {
            softly.assertThat(work.reclaimCount)
                .describedAs("Expected reclaimCount=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun hasNextAttemptAt(expected: DateTime) {
            softly.assertThat(work.nextAttemptAt)
                .describedAs("Expected nextAttemptAt=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun hasReviveCount(expected: Long) {
            softly.assertThat(work.reviveCount)
                .describedAs("Expected reviveCount=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun hasLastRevivedAt(expected: DateTime) {
            softly.assertThat(work.lastRevivedAt)
                .describedAs("Expected lastRevivedAt=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun hasNoLastRevivedAt() {
            softly.assertThat(work.lastRevivedAt)
                .describedAs("Expected no lastRevivedAt. Actual work=$work")
                .isNull()
        }

        fun hasNoClaimOwnership() {
            softly.assertThat(work.claimToken)
                .describedAs("Expected no claim token. Actual work=$work")
                .isNull()
            softly.assertThat(work.claimExpiresAt)
                .describedAs("Expected no claim expiry. Actual work=$work")
                .isNull()
        }

        fun hasNoLastError() {
            softly.assertThat(work.lastError)
                .describedAs("Expected no last error. Actual work=$work")
                .isNull()
        }

        fun hasLastError(expected: PostTransactionWorkError) {
            softly.assertThat(work.lastError)
                .describedAs("Expected lastError=$expected. Actual work=$work")
                .isEqualTo(expected)
        }

        fun <M : Message<M, *>> hasPayloadProto(expected: M) {
            val actual = expected.adapter.decode(work.payload.toByteArray())
            softly.assertThat(actual)
                .describedAs("Expected payload proto=$expected. Actual decoded=$actual")
                .isEqualTo(expected)
        }

        fun hasPayloadText(expected: String) {
            val actual = String(work.payload.toByteArray())
            softly.assertThat(actual)
                .describedAs("Expected payload text=$expected. Actual text=$actual")
                .isEqualTo(expected)
        }
    }

    companion object {
        const val DEFAULT_CLAIM_BUCKET = 42L
        const val DEFAULT_CLAIM_LIMIT = 10L
        const val DEFAULT_MAX_RECLAIM_CYCLES = 5
        const val DEFAULT_PAYLOAD = "payload"
        const val DEFAULT_SUBJECT = "subject"
        val DEFAULT_NOW: DateTime = DateTime(2026, 6, 15, 12, 0, 0, DateTimeZone.UTC)
        val DEFAULT_CLAIM_EXPIRES_AT: DateTime = DateTime(2026, 6, 15, 12, 5, 0, DateTimeZone.UTC)
        val DEFAULT_DEAD_LETTER_ERROR: PostTransactionWorkError =
            PostTransactionWorkError(message = "seed-dead-letter", type = "SeedError")

        private val UNUSED_CONNECTION: Connection = Proxy.newProxyInstance(
            Connection::class.java.classLoader,
            arrayOf(Connection::class.java),
        ) { _, method, _ ->
            throw UnsupportedOperationException(
                "FakePostTransactionWorkStore should not use the JDBC connection: ${method.name}",
            )
        } as Connection

        fun payload(value: String): PostTransactionWorkPayload {
            return PostTransactionWorkPayload.of(value.toByteArray())
        }

        fun uniqueQueueName(): String {
            return "post-transaction-work-test-${UUID.randomUUID()}"
        }
    }
}
