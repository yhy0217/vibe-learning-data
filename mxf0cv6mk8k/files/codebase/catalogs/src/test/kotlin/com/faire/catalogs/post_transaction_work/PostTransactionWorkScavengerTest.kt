package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ClaimOutcome
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Claimant
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ScavengerSweepDuration
import com.faire.common.mapToSet
import com.faire.core.executors.MinimalFaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.proto.data.TestRequest
import io.opentracing.mock.MockTracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.sql.Connection
import java.util.concurrent.CopyOnWriteArrayList

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkScavengerTest {
    private val store = FakePostTransactionWorkStore()
    private val tester = PostTransactionWorkStoreTester(store)
    private val clock = TestClock(PostTransactionWorkStoreTester.DEFAULT_NOW)
    private val handled = CopyOnWriteArrayList<String>()

    @Test
    fun `sweeps every registered queue and processes due work regardless of bucket`() {
        val queueA = PostTransactionWorkStoreTester.uniqueQueueName()
        val queueB = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertPending(
            queueA,
            claimBucket = 1,
            payload = payloadFor("a"),
            nextAttemptAt = clock.currentDateTime(),
        )
        tester.insertPending(
            queueB,
            claimBucket = 3,
            payload = payloadFor("b"),
            nextAttemptAt = clock.currentDateTime(),
        )

        createScavenger(store, queueA, queueB).doWork(leaseIndex = 1)

        assertThat(handled).containsExactlyInAnyOrder("a", "b")
        assertScavengedOnce(queueA)
        assertScavengedOnce(queueB)
    }

    @Test
    fun `a queue that fails to claim does not stop the others from being swept`() {
        val failingQueue = PostTransactionWorkStoreTester.uniqueQueueName()
        val healthyQueue = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertPending(
            healthyQueue,
            claimBucket = 1,
            payload = payloadFor("healthy"),
            nextAttemptAt = clock.currentDateTime(),
        )
        val failingStore = object : PostTransactionWorkStore by store {
            override fun claimDue(
                connection: Connection,
                request: PostTransactionWorkClaimRequest,
            ): List<PostTransactionWorkClaim> {
                check(request.queueName != failingQueue) { "simulated database failure" }
                return store.claimDue(connection, request)
            }
        }

        createScavenger(failingStore, failingQueue, healthyQueue).doWork(leaseIndex = 1)

        assertThat(handled).containsExactly("healthy")
        assertSweepTracked(healthyQueue)
        assertSweepTracked(failingQueue)
    }

    private fun assertScavengedOnce(queueName: String) {
        assertThatMetric(ClaimOutcome)
            .withLabels(
                ClaimOutcome.Labels.QUEUE_NAME withValue queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                ClaimOutcome.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                ClaimOutcome.Labels.CLAIMANT withValue Claimant.SCAVENGER,
                ClaimOutcome.Labels.OUTCOME withValue ClaimOutcome.Result.SUCCEEDED,
            )
            .hasCountOf(1)
    }

    private fun assertSweepTracked(queueName: String) {
        assertThatMetric(ScavengerSweepDuration)
            .withLabels(ScavengerSweepDuration.Labels.QUEUE_NAME withValue queueName)
            .hasCountOf(1)
    }

    private fun payloadFor(value: String): PostTransactionWorkPayload =
        PostTransactionWorkPayload.of(TestRequest(testParameter = value).encode())

    private fun createScavenger(
        store: PostTransactionWorkStore,
        vararg queueNames: String,
    ): PostTransactionWorkScavenger {
        return PostTransactionWorkScavenger(
            configs = queueNames.mapToSet { queueConfig(it) },
            store = store,
            connectionScope = tester.connectionScope,
            clock = clock,
            tracer = MockTracer(),
            faireExecutors = MinimalFaireExecutors(),
        )
    }

    private fun queueConfig(queueName: String): PostTransactionWorkQueueConfig<*> {
        return PostTransactionWorkQueueConfig(
            queueName = queueName,
            payloadAdapter = TestRequest.ADAPTER,
            handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
                handled.add(payload.testParameter)
            },
            owningProductArea = ProductArea.COCKROACH_DB,
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 1) },
            shardSpace = PostTransactionWorkShardSpace(claimBuckets = 4),
        )
    }
}
