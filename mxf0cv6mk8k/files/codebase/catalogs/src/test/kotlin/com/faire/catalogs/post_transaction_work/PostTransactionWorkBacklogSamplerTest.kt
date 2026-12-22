package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Backlog
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Backlog.State
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.OldestDueAge
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.time.TestClock
import com.faire.proto.data.TestRequest
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.sql.Connection
import kotlin.time.Duration.Companion.minutes

private val OWNER = ProductArea.COCKROACH_DB

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkBacklogSamplerTest {
    private val store = FakePostTransactionWorkStore()
    private val tester = PostTransactionWorkStoreTester(store)
    private val clock = TestClock(PostTransactionWorkStoreTester.DEFAULT_NOW)

    @Test
    fun `records a queue's backlog by state and how long its oldest due row has waited`() {
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertPending(queueName, claimBucket = 1, nextAttemptAt = clock.currentDateTime().minusMinutes(3))
        tester.insertPending(queueName, claimBucket = 2, nextAttemptAt = clock.currentDateTime())
        tester.insertDeadLettered(queueName, claimBucket = 3)

        createSampler(store, queueName).doWork(leaseIndex = 1)

        assertBacklog(queueName, State.DUE, expected = 2)
        assertBacklog(queueName, State.RETRY_BACKOFF, expected = 0)
        assertBacklog(queueName, State.IN_FLIGHT, expected = 0)
        assertBacklog(queueName, State.CLAIM_EXPIRED, expected = 0)
        assertBacklog(queueName, State.DEAD_LETTERED, expected = 1)
        assertOldestDueAge(queueName, expected = 3.minutes.inWholeMilliseconds)
    }

    @Test
    fun `records zero oldest-due age when nothing is due`() {
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertPending(queueName, nextAttemptAt = clock.currentDateTime().plusMinutes(5))

        createSampler(store, queueName).doWork(leaseIndex = 1)

        assertBacklog(queueName, State.RETRY_BACKOFF, expected = 1)
        assertOldestDueAge(queueName, expected = 0)
    }

    @Test
    fun `a queue that fails to sample does not stop the others from being sampled`() {
        val failingQueue = PostTransactionWorkStoreTester.uniqueQueueName()
        val healthyQueue = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertPending(healthyQueue, nextAttemptAt = clock.currentDateTime())
        val failingStore = object : PostTransactionWorkStore by store {
            override fun backlog(connection: Connection, queueName: String, now: DateTime): PostTransactionWorkBacklog {
                check(queueName != failingQueue) { "simulated database failure" }
                return store.backlog(connection, queueName, now)
            }
        }

        createSampler(failingStore, failingQueue, healthyQueue).doWork(leaseIndex = 1)

        assertBacklog(healthyQueue, State.DUE, expected = 1)
        assertThatMetric(Backlog)
            .withLabelsFrom(OWNER)
            .withLabels(
                Backlog.Labels.QUEUE_NAME withValue failingQueue,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.LOW,
                Backlog.Labels.STATE.withAnyValue,
            )
            .recordedNoMetrics()
    }

    private fun assertBacklog(queueName: String, state: State, expected: Long) {
        assertThatMetric(Backlog)
            .withLabelsFrom(OWNER)
            .withLabels(
                Backlog.Labels.QUEUE_NAME withValue queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.LOW,
                Backlog.Labels.STATE withValue state,
            )
            .hasValueOf(expected)
    }

    private fun assertOldestDueAge(queueName: String, expected: Long) {
        assertThatMetric(OldestDueAge)
            .withLabelsFrom(OWNER)
            .withLabels(
                OldestDueAge.Labels.QUEUE_NAME withValue queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.LOW,
            )
            .hasValueOf(expected)
    }

    private fun createSampler(
        store: PostTransactionWorkStore,
        vararg queueNames: String,
    ): PostTransactionWorkBacklogSampler {
        return PostTransactionWorkBacklogSampler(
            configs = queueNames.mapToSet { queueName -> queueConfig(queueName) },
            store = store,
            connectionScope = tester.connectionScope,
            clock = clock,
        )
    }

    private fun queueConfig(queueName: String): PostTransactionWorkQueueConfig<*> {
        return PostTransactionWorkQueueConfig(
            queueName = queueName,
            payloadAdapter = TestRequest.ADAPTER,
            handler = FakePostTransactionWorkHandler<TestRequest>(),
            owningProductArea = OWNER,
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 1) },
            priority = PostTransactionWorkPriority.LOW,
        )
    }
}
