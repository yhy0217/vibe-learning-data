package com.faire.catalogs.post_transaction_work.backfill

import app.cash.backfila.client.spi.BackfilaParametersOperator
import app.cash.backfila.client.spi.parametersToBytes
import app.cash.backfila.protos.clientservice.GetNextBatchRangeRequest
import app.cash.backfila.protos.clientservice.PrepareBackfillRequest
import app.cash.backfila.protos.clientservice.RunBatchRequest
import com.faire.catalogs.TestDb
import com.faire.catalogs.post_transaction_work.ConnectionScope
import com.faire.catalogs.post_transaction_work.PostTransactionWorkError
import com.faire.catalogs.post_transaction_work.PostTransactionWorkKey
import com.faire.catalogs.post_transaction_work.PostTransactionWorkOutcome
import com.faire.catalogs.post_transaction_work.PostTransactionWorkState
import com.faire.catalogs.post_transaction_work.PostTransactionWorkStoreTester
import com.faire.catalogs.post_transaction_work.createPostTransactionWorkStore
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import okio.ByteString
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import java.sql.Connection
import kotlin.time.Duration.Companion.hours

/**
 * Runs the dead-letter re-enqueue backfill end to end against the real CockroachDB store: Backfila's prepare, keyset
 * batching, and wet batches over real SQL, with dead-letters keyed by database-stamped `created_at`. It proves the
 * revival itself -- every dead-letter in the run is reset to a fresh, claimable pending budget with its revival
 * recorded -- rather than any queue's handler, which the normal worker exercises separately.
 */
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkReEnqueueBackfillTest {
    companion object {
        @JvmField
        @RegisterExtension
        val db = TestDb.create()

        private val HANDLER_ERROR = PostTransactionWorkError(message = "handler-bug", type = "IllegalStateException")
    }

    private val store = createPostTransactionWorkStore()
    private val connectionScope = object : ConnectionScope {
        override fun <T> execute(block: (Connection) -> T): T = db.withConnection(block)
    }
    private val clock = TestClock(PostTransactionWorkStoreTester.DEFAULT_NOW.plusHours(1))
    private val tester = PostTransactionWorkStoreTester(store = store, connectionScope = connectionScope)
    private val registeredQueueNames = mutableSetOf<String>()
    private val operator = PostTransactionWorkReEnqueueBackfillOperator(
        reEnqueuer = PostTransactionWorkReEnqueuer(connectionScope, store, clock),
        parametersOperator = BackfilaParametersOperator(ReEnqueueDeadLettersParameters::class),
        registeredQueueNames = registeredQueueNames,
    )

    @Test
    fun `a heal revives every dead-letter in the queue to a fresh pending budget that workers claim again`() {
        val queueName = registeredQueue()
        val deadLetters = (1..3).map { bucket ->
            tester.insertDeadLettered(
                queueName = queueName,
                claimBucket = bucket.toLong(),
                attemptCount = 3,
                reclaimCount = 1,
                lastError = HANDLER_ERROR,
            )
        }
        val pending = tester.insertPending(queueName = queueName, claimBucket = 4)
        val succeeded = insertSucceeded(queueName, claimBucket = 5)
        val revivedAt = clock.currentDateTime()

        val batchCount = heal(queueName, batchSize = 2)

        assertThat(batchCount)
            .describedAs("Three dead-letters page into two keyset batches at batch size two")
            .isEqualTo(2)
        assertThat(tester.countDeadLettered(queueName))
            .describedAs("A wet heal drains every dead-letter in the queue")
            .isEqualTo(0L)
        for (key in deadLetters) {
            tester.assertWork(key, reason = "A revived row gets a fresh pending budget and keeps its failure context") {
                hasState(PostTransactionWorkState.PENDING)
                hasAttemptCount(0)
                hasReclaimCount(0)
                hasNoClaimOwnership()
                hasNextAttemptAt(revivedAt)
                hasReviveCount(1)
                hasLastRevivedAt(revivedAt)
                hasLastError(HANDLER_ERROR)
            }
        }
        tester.assertWork(pending, reason = "Healthy pending work is not a dead-letter, so a heal never touches it") {
            hasState(PostTransactionWorkState.PENDING)
            hasReviveCount(0)
            hasNoLastRevivedAt()
        }
        tester.assertWork(succeeded, reason = "Terminal success is not a dead-letter, so a heal never touches it") {
            hasState(PostTransactionWorkState.SUCCEEDED)
            hasReviveCount(0)
        }
        assertThatMetric(PostTransactionWorkReEnqueueBackfillMetric)
            .withLabels(
                PostTransactionWorkReEnqueueBackfillMetric.Labels.QUEUE_NAME withValue queueName,
                PostTransactionWorkReEnqueueBackfillMetric.Labels.RUN withValue
                    PostTransactionWorkReEnqueueBackfillMetric.Run.WET_RUN,
            )
            .hasCountOf(3)

        val claims = deadLetters.flatMap { key -> tester.claimDue(queueName, key.claimBucket, now = revivedAt) }

        tester.assertSelectedClaimKeys(
            reason = "Every revived row is immediately due, so the normal claim path picks it up again",
            actualClaims = claims,
            expectedKeys = deadLetters,
        )
        assertThat(claims.map { it.attemptCount })
            .describedAs("A revived row is claimed with its retry budget reset")
            .containsOnly(0L)
    }

    @Test
    fun `a row that dead-letters again after a revival is revived again and keeps its revival history`() {
        val queueName = registeredQueue()
        val key = tester.insertDeadLettered(queueName = queueName, lastError = HANDLER_ERROR)
        val firstRevivedAt = clock.currentDateTime()
        heal(queueName)
        deadLetterAgain(key, now = firstRevivedAt)
        clock.advance(1.hours.inWholeMilliseconds)
        val secondRevivedAt = clock.currentDateTime()

        heal(queueName)

        tester.assertWork(key, reason = "A chronic dead-letter is revived again and its revive count keeps climbing") {
            hasState(PostTransactionWorkState.PENDING)
            hasAttemptCount(0)
            hasNextAttemptAt(secondRevivedAt)
            hasReviveCount(2)
            hasLastRevivedAt(secondRevivedAt)
        }
    }

    // Drives one wet heal of queueName the way Backfila does -- prepare, then page and run batches until a partition
    // returns none -- and returns the number of batches run.
    private fun heal(queueName: String, batchSize: Long = 10L): Int {
        val prepared = operator.prepareBackfill(
            PrepareBackfillRequest.Builder()
                .dry_run(false)
                .parameters(parametersToBytes(ReEnqueueDeadLettersParameters(queueName = queueName)))
                .build(),
        )
        assertThat(prepared.partitions.map { it.partition_name })
            .describedAs("A queue-filtered heal yields exactly the requested partition")
            .containsExactly(queueName)

        var batchCount = 0
        prepared.partitions.forEach { partition ->
            var previousEnd: ByteString? = null
            while (true) {
                val batches = operator.getNextBatchRange(
                    GetNextBatchRangeRequest.Builder()
                        .partition_name(partition.partition_name)
                        .backfill_range(partition.backfill_range)
                        .batch_size(batchSize)
                        .compute_count_limit(1L)
                        .previous_end_key(previousEnd)
                        .build(),
                ).batches
                if (batches.isEmpty()) {
                    break
                }
                for (batch in batches) {
                    operator.runBatch(
                        RunBatchRequest.Builder()
                            .partition_name(partition.partition_name)
                            .batch_range(batch.batch_range)
                            .dry_run(false)
                            .build(),
                    )
                }
                batchCount += batches.size
                previousEnd = batches.last().batch_range.end
            }
        }
        return batchCount
    }

    private fun registeredQueue(): String {
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        registeredQueueNames.add(queueName)
        return queueName
    }

    private fun insertSucceeded(queueName: String, claimBucket: Long): PostTransactionWorkKey {
        val key = tester.insertPending(queueName = queueName, claimBucket = claimBucket)
        val claim = tester.claimDue(queueName = queueName, claimBucket = claimBucket).single()
        tester.writeOutcome(
            claim = claim,
            outcome = PostTransactionWorkOutcome.Succeeded(recordedAt = PostTransactionWorkStoreTester.DEFAULT_NOW),
        )
        return key
    }

    private fun deadLetterAgain(key: PostTransactionWorkKey, now: DateTime) {
        val claim = tester.claimDue(queueName = key.queueName, claimBucket = key.claimBucket, now = now).single()
        tester.writeOutcome(
            claim = claim,
            outcome = PostTransactionWorkOutcome.DeadLettered(
                attemptCount = 1,
                recordedAt = now,
                lastError = HANDLER_ERROR,
            ),
        )
    }
}
