package com.faire.catalogs.post_transaction_work.backfill

import app.cash.backfila.client.spi.BackfilaParametersOperator
import app.cash.backfila.client.spi.parametersToBytes
import app.cash.backfila.protos.clientservice.GetNextBatchRangeRequest
import app.cash.backfila.protos.clientservice.GetNextBatchRangeResponse
import app.cash.backfila.protos.clientservice.KeyRange
import app.cash.backfila.protos.clientservice.PrepareBackfillRequest
import app.cash.backfila.protos.clientservice.PrepareBackfillResponse
import app.cash.backfila.protos.clientservice.RunBatchRequest
import com.faire.catalogs.post_transaction_work.ConnectionScope
import com.faire.catalogs.post_transaction_work.FakePostTransactionWorkStore
import com.faire.catalogs.post_transaction_work.PostTransactionWorkDeadLetterKey
import com.faire.catalogs.post_transaction_work.PostTransactionWorkKey
import com.faire.catalogs.post_transaction_work.PostTransactionWorkState
import com.faire.catalogs.post_transaction_work.PostTransactionWorkStoreTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.lang.reflect.Proxy
import java.sql.Connection

@TagProductArea(ProductArea.COCKROACH_DB)
@ExtendWith(TestMetricsExtension::class)
internal class PostTransactionWorkReEnqueueBackfillOperatorTest {
    private val store = FakePostTransactionWorkStore()
    private val connectionScope = object : ConnectionScope {
        override fun <T> execute(block: (Connection) -> T): T = block(UNUSED_CONNECTION)
    }
    private val clock = TestClock(PostTransactionWorkStoreTester.DEFAULT_NOW)
    private val nowStamp: DateTime = clock.currentDateTime()
    private val tester = PostTransactionWorkStoreTester(store, connectionScope)
    private val registeredQueueNames = mutableSetOf<String>()
    private val operator = PostTransactionWorkReEnqueueBackfillOperator(
        reEnqueuer = PostTransactionWorkReEnqueuer(connectionScope, store, clock),
        parametersOperator = BackfilaParametersOperator(ReEnqueueDeadLettersParameters::class),
        registeredQueueNames = registeredQueueNames,
    )

    @Test
    fun `prepareBackfill maps each registered queue with dead-letters to a partition with its key bounds and count`() {
        val base = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(30)
        val queueA = registeredQueue()
        val oldestInA = tester.insertDeadLettered(queueA, claimBucket = 1, createdAt = base.plusSeconds(1))
        val newestInA = tester.insertDeadLettered(queueA, claimBucket = 2, createdAt = base.plusSeconds(3))
        val queueB = registeredQueue()
        tester.insertDeadLettered(queueB, claimBucket = 3, createdAt = base.plusSeconds(2))
        // A registered queue with only healthy pending work must not surface as a heal partition.
        tester.insertPending(queueName = registeredQueue())
        // Dead-letters in a queue the service no longer registers have no worker, so they are never revived.
        tester.insertDeadLettered(PostTransactionWorkStoreTester.uniqueQueueName(), claimBucket = 4)

        val response = prepare()

        assertThat(response.partitions.map { it.partition_name })
            .describedAs("Only registered queues with dead-letters become partitions")
            .containsExactlyInAnyOrder(queueA, queueB)
        val partitionA = response.partitions.single { it.partition_name == queueA }
        assertThat(partitionA.estimated_record_count)
            .describedAs("A partition estimates the count of dead-letters in its queue")
            .isEqualTo(2L)
        assertThat(PostTransactionWorkDeadLetterCursor.decode(requireNotNull(partitionA.backfill_range.start)))
            .describedAs("A partition's range starts at its oldest dead-letter")
            .isEqualTo(deadLetterKey(oldestInA, base.plusSeconds(1)))
        assertThat(PostTransactionWorkDeadLetterCursor.decode(requireNotNull(partitionA.backfill_range.end)))
            .describedAs("A partition's range ends at its newest dead-letter")
            .isEqualTo(deadLetterKey(newestInA, base.plusSeconds(3)))
    }

    @Test
    fun `a wet heal re-enqueues every dead-letter across partitions in keyset batches`() {
        val queueA = registeredQueue()
        val queueB = registeredQueue()
        val healed = (1..3).map { tester.insertDeadLettered(queueA, claimBucket = it.toLong()) } +
            (4..5).map { tester.insertDeadLettered(queueB, claimBucket = it.toLong()) }

        val response = prepare()
        val batchCounts = response.partitions.associate { partition ->
            val batches = collectBatches(partition, batchSize = 2)
            runBatches(partition.partition_name, batches, dryRun = false)
            partition.partition_name to batches.size
        }

        assertThat(batchCounts.getValue(queueA))
            .describedAs("Three dead-letters page into two batches at batch size two")
            .isEqualTo(2)
        assertThat(listOf(tester.countDeadLettered(queueA), tester.countDeadLettered(queueB)))
            .describedAs("A wet heal drains every dead-letter across all partitions")
            .containsOnly(0L)
        assertThatMetric(PostTransactionWorkReEnqueueBackfillMetric)
            .withLabels(
                PostTransactionWorkReEnqueueBackfillMetric.Labels.QUEUE_NAME withValue queueA,
                PostTransactionWorkReEnqueueBackfillMetric.Labels.RUN withValue
                    PostTransactionWorkReEnqueueBackfillMetric.Run.WET_RUN,
            )
            .hasCountOf(3)
        for (key in healed) {
            tester.assertWork(key, reason = "Every healed row is reset to pending and its revival recorded") {
                hasState(PostTransactionWorkState.PENDING)
                hasReviveCount(1)
                hasLastRevivedAt(nowStamp)
            }
        }
    }

    @Test
    fun `a dry-run heal reports counts without mutating rows`() {
        val queueName = registeredQueue()
        val deadKeys = (1..2).map { tester.insertDeadLettered(queueName, claimBucket = it.toLong()) }

        val response = prepare(dryRun = true)
        response.partitions.forEach { partition ->
            runBatches(partition.partition_name, collectBatches(partition, batchSize = 2), dryRun = true)
        }

        assertThat(tester.countDeadLettered(queueName))
            .describedAs("A dry run leaves every dead-letter in place")
            .isEqualTo(2L)
        assertThatMetric(PostTransactionWorkReEnqueueBackfillMetric)
            .withLabels(
                PostTransactionWorkReEnqueueBackfillMetric.Labels.QUEUE_NAME withValue queueName,
                PostTransactionWorkReEnqueueBackfillMetric.Labels.RUN withValue
                    PostTransactionWorkReEnqueueBackfillMetric.Run.DRY_RUN,
            )
            .hasCountOf(2)
        for (key in deadKeys) {
            tester.assertWork(key, reason = "A dry run never resets a row or touches its revive count") {
                hasState(PostTransactionWorkState.DEAD_LETTERED)
                hasReviveCount(0)
                hasNoLastRevivedAt()
            }
        }
    }

    @Test
    fun `the queueName parameter narrows the heal to one queue`() {
        val queueA = registeredQueue()
        val queueB = registeredQueue()
        val deadInA = tester.insertDeadLettered(queueA, claimBucket = 1)
        val deadInB = tester.insertDeadLettered(queueB, claimBucket = 2)

        val response = prepare(parameters = ReEnqueueDeadLettersParameters(queueName = queueA))

        assertThat(response.partitions.map { it.partition_name })
            .describedAs("A queue filter yields only the requested partition")
            .containsExactly(queueA)
        response.partitions.forEach { partition ->
            runBatches(partition.partition_name, collectBatches(partition, batchSize = 10), dryRun = false)
        }
        tester.assertWorkState("The requested queue is healed", deadInA, PostTransactionWorkState.PENDING)
        tester.assertWorkState("Other queues are untouched", deadInB, PostTransactionWorkState.DEAD_LETTERED)
    }

    @Test
    fun `the queueName parameter rejects a queue the service does not register`() {
        val unregisteredQueue = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertDeadLettered(unregisteredQueue)

        assertThatThrownBy { prepare(parameters = ReEnqueueDeadLettersParameters(queueName = unregisteredQueue)) }
            .describedAs("Reviving an unregistered queue would leave rows no worker picks up, so the run fails fast")
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Queue '$unregisteredQueue' is not registered")
    }

    @Test
    fun `a dead-letter keyed below the prepared range is left for a later run`() {
        val base = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(30)
        val queueName = registeredQueue()
        val inRange = listOf(
            tester.insertDeadLettered(queueName, claimBucket = 1, createdAt = base.plusSeconds(2)),
            tester.insertDeadLettered(queueName, claimBucket = 2, createdAt = base.plusSeconds(3)),
        )
        val partition = prepare().partitions.single()
        // An older row dead-letters after prepare, so its key sorts below the partition's fixed low end.
        val belowRange = tester.insertDeadLettered(queueName, claimBucket = 3, createdAt = base.plusSeconds(1))

        runBatches(queueName, collectBatches(partition, batchSize = 10), dryRun = false)

        for (key in inRange) {
            tester.assertWorkState("Rows in the prepared range are healed", key, PostTransactionWorkState.PENDING)
        }
        tester.assertWorkState(
            "A row below the prepared range waits for a later run",
            belowRange,
            PostTransactionWorkState.DEAD_LETTERED,
        )
    }

    @Test
    fun `getNextBatchRange rejects a non-positive compute count limit`() {
        tester.insertDeadLettered(registeredQueue())
        val partition = prepare().partitions.single()

        assertThatThrownBy {
            operator.getNextBatchRange(
                GetNextBatchRangeRequest.Builder()
                    .partition_name(partition.partition_name)
                    .backfill_range(partition.backfill_range)
                    .batch_size(10L)
                    .compute_count_limit(0L)
                    .build(),
            )
        }
            .describedAs("A zero limit would return no batches, which Backfila reads as a finished partition")
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("compute count limit must be > 0")
    }

    @Test
    fun `prepareBackfill rejects a custom key range`() {
        assertThatThrownBy { prepare(range = KeyRange.Builder().start("1".encodeUtf8()).build()) }
            .describedAs("The cursor is an opaque binary key, so runs narrow by queueName instead of a typed range")
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Custom key ranges are not supported")
    }

    private fun registeredQueue(): String {
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        registeredQueueNames.add(queueName)
        return queueName
    }

    // Backfila always sends dry_run and parameters on prepare; Cash's parameter parsing requires dry_run to be set.
    private fun prepare(
        dryRun: Boolean = false,
        parameters: ReEnqueueDeadLettersParameters = ReEnqueueDeadLettersParameters(),
        range: KeyRange? = null,
    ): PrepareBackfillResponse {
        return operator.prepareBackfill(
            PrepareBackfillRequest.Builder()
                .dry_run(dryRun)
                .parameters(parametersToBytes(parameters))
                .range(range)
                .build(),
        )
    }

    private fun collectBatches(
        partition: PrepareBackfillResponse.Partition,
        batchSize: Long,
    ): List<GetNextBatchRangeResponse.Batch> {
        val batches = ArrayList<GetNextBatchRangeResponse.Batch>()
        var previousEnd: ByteString? = null
        while (true) {
            val response = operator.getNextBatchRange(
                GetNextBatchRangeRequest.Builder()
                    .partition_name(partition.partition_name)
                    .backfill_range(partition.backfill_range)
                    .batch_size(batchSize)
                    .compute_count_limit(1L)
                    .previous_end_key(previousEnd)
                    .build(),
            )
            if (response.batches.isEmpty()) {
                break
            }
            batches.addAll(response.batches)
            previousEnd = response.batches.last().batch_range.end
        }
        return batches
    }

    private fun runBatches(
        partitionName: String,
        batches: List<GetNextBatchRangeResponse.Batch>,
        dryRun: Boolean,
    ) {
        for (batch in batches) {
            operator.runBatch(
                RunBatchRequest.Builder()
                    .partition_name(partitionName)
                    .batch_range(batch.batch_range)
                    .dry_run(dryRun)
                    .build(),
            )
        }
    }

    private fun deadLetterKey(key: PostTransactionWorkKey, createdAt: DateTime): PostTransactionWorkDeadLetterKey {
        return PostTransactionWorkDeadLetterKey(createdAt = createdAt, workId = key.workId)
    }
}

private val UNUSED_CONNECTION: Connection = Proxy.newProxyInstance(
    Connection::class.java.classLoader,
    arrayOf(Connection::class.java),
) { _, method, _ ->
    throw UnsupportedOperationException(
        "FakePostTransactionWorkStore should not use the JDBC connection: ${method.name}",
    )
} as Connection
