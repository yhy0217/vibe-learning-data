package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkErrors.REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR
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
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ProcessingLatency
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Reclaim
import com.faire.core.env.FakeEnvModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.executors.MinimalFaireExecutors
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.metrics.NoOpMetricsModule
import com.faire.proto.data.TestRequest
import com.google.inject.Guice
import io.opentracing.Tracer
import io.opentracing.mock.MockTracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.sql.Connection
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val UNUSED_CONNECTION: Connection = java.lang.reflect.Proxy.newProxyInstance(
    Connection::class.java.classLoader,
    arrayOf(Connection::class.java),
) { _, method, _ ->
    throw UnsupportedOperationException("Unused connection: ${method.name}")
} as Connection

@TagProductArea(ProductArea.COCKROACH_DB)
@ExtendWith(TestMetricsExtension::class)
internal class WorkerTest {
    private lateinit var store: FakePostTransactionWorkStore
    private lateinit var tester: PostTransactionWorkStoreTester
    private lateinit var clock: TestClock
    private val handledPayloads = CopyOnWriteArrayList<TestRequest>()
    private val createdWorkers = mutableListOf<AutoCloseable>()

    private val realFaireExecutors: FaireExecutors by lazy {
        Guice.createInjector(
            NoOpMetricsModule,
            FakeEnvModule,
            FaireExecutorsModule(),
        ).getInstance(FaireExecutors::class.java)
    }

    private val handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
        handledPayloads.add(payload)
    }

    private val dynamicConfig = PostTransactionWorkDynamicConfig(claimLeases = 2)

    private val config = PostTransactionWorkQueueConfig(
        queueName = "test_queue",
        payloadAdapter = TestRequest.ADAPTER,
        handler = handler,
        owningProductArea = ProductArea.COCKROACH_DB,
        dynamicConfigProvider = { dynamicConfig },
        shardSpace = PostTransactionWorkShardSpace(claimBuckets = 4),
        maxAttempts = 3,
    )

    @BeforeEach
    fun setUp() {
        store = FakePostTransactionWorkStore()
        tester = PostTransactionWorkStoreTester(store)
        clock = TestClock(PostTransactionWorkStoreTester.DEFAULT_NOW)
        handledPayloads.clear()
    }

    @AfterEach
    fun closeWorkers() {
        for (worker in createdWorkers) {
            worker.close()
        }
        createdWorkers.clear()
    }

    @Test
    fun `pollBucket forces a custom query plan on the lease transaction before claiming`() {
        createWorker().pollBucket(0)

        assertThat(store.forcedCustomQueryPlan)
            .describedAs("The lease transaction should pin CockroachDB to a custom query plan before claiming")
            .isTrue()
    }

    @Test
    fun `runOnce polls only buckets owned by the current lease`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket0").encode()),
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 1,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket1").encode()),
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 2,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket2").encode()),
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 3,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket3").encode()),
        )
        val worker = createWorker()

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(1))

        assertThat(handledPayloads.map { it.testParameter })
            .containsExactlyInAnyOrder("bucket1", "bucket3")
    }

    @Test
    fun `pollBucket claims due work and invokes handler with deserialized payload`() {
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "hello").encode()),
        )
        val worker = createWorker()

        worker.pollBucket(0)

        assertThat(handledPayloads).hasSize(1)
        assertThat(handledPayloads.single().testParameter).isEqualTo("hello")
        tester.assertWork(key) {
            hasState(PostTransactionWorkState.SUCCEEDED)
        }
        assertClaimOutcome(ClaimOutcome.Result.SUCCEEDED)
    }

    @Test
    fun `pollBucket processes claims even if the successful poll callback throws`() {
        val key = tester.insertPending(
            queueName = config.queueName,
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "hello").encode()),
        )

        createWorker().pollBucket(0) { error("simulated telemetry failure") }

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.SUCCEEDED)
        }
    }

    @Test
    fun `records end-to-end latency from publish to success`() {
        val clockedStore = FakePostTransactionWorkStore(clock)
        PostTransactionWorkStoreTester(clockedStore).insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "timed").encode()),
            nextAttemptAt = clock.currentDateTime(),
        )
        clock.advance(45.seconds.inWholeMilliseconds)

        createWorker(store = clockedStore).pollBucket(0)

        assertThatMetric(EndToEndLatency)
            .withLabels(
                EndToEndLatency.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                EndToEndLatency.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
            )
            .hasMaxValueOf(45.seconds.inWholeMilliseconds)
    }

    @Test
    fun `queue-scoped metrics are tagged with the queue's owner and priority`() {
        val ownedConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
                check(payload.testParameter != "fail") { "simulated" }
            },
            maxAttempts = 1,
            priority = PostTransactionWorkPriority.CRITICAL,
        )
        val clockedStore = FakePostTransactionWorkStore(clock)
        for (parameter in listOf("ok", "fail")) {
            PostTransactionWorkStoreTester(clockedStore).insertPending(
                queueName = "test_queue",
                claimBucket = 0,
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = parameter).encode()),
                nextAttemptAt = clock.currentDateTime(),
            )
        }

        createWorker(config = ownedConfig, store = clockedStore).pollBucket(0)

        assertThat(listOf(ClaimOutcome.Result.SUCCEEDED, ClaimOutcome.Result.DEAD_LETTERED)).allSatisfy { result ->
            assertThatMetric(ClaimOutcome)
                .withLabelsFrom(ProductArea.COCKROACH_DB)
                .withLabels(
                    ClaimOutcome.Labels.QUEUE_NAME withValue "test_queue",
                    PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue
                        PostTransactionWorkPriority.CRITICAL,
                    ClaimOutcome.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                    ClaimOutcome.Labels.CLAIMANT withValue Claimant.OWNER,
                    ClaimOutcome.Labels.OUTCOME withValue result,
                )
                .hasCountOf(1)
        }
        assertThatMetric(DeadLetter)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                DeadLetter.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.CRITICAL,
                DeadLetter.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                DeadLetter.Labels.REASON withValue DeadLetter.Reason.MAX_ATTEMPTS,
            )
            .hasCountOf(1)
        assertThatMetric(ProcessingLatency)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                ProcessingLatency.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.CRITICAL,
                ProcessingLatency.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                ProcessingLatency.Labels.SUCCESS withValue false,
            )
            .hasCountOf(1L)
        assertThatMetric(PickupLatency)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                PickupLatency.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.CRITICAL,
                PickupLatency.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                PickupLatency.Labels.CLAIMANT withValue Claimant.OWNER,
            )
            .hasCountOf(2L)
        assertThatMetric(EndToEndLatency)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                EndToEndLatency.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.CRITICAL,
                EndToEndLatency.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
            )
            .hasCountOf(1L)
    }

    @Test
    fun `pollBucket attributes coalesced work to the queue's owner and priority`() {
        val coalescingConfig = config.copy(
            owningProductArea = ProductArea.BRAND_PORTAL_SEARCH,
            subjectIsUnitOfWork = true,
            priority = PostTransactionWorkPriority.CRITICAL,
        )
        val clockedStore = FakePostTransactionWorkStore(clock)
        val clockedTester = PostTransactionWorkStoreTester(clockedStore)
        for (parameter in listOf("stale-1", "stale-2", "latest")) {
            clockedTester.insertPending(
                queueName = "test_queue",
                claimBucket = 0,
                subject = "coalesce-subject",
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = parameter).encode()),
                nextAttemptAt = clock.currentDateTime(),
            )
            clock.advance(1.seconds.inWholeMilliseconds)
        }

        createWorker(
            config = coalescingConfig,
            store = clockedStore,
            faireExecutors = realFaireExecutors,
        ).pollBucket(0)

        assertThat(handledPayloads.map { it.testParameter }).containsExactly("latest")
        assertThatMetric(Coalesced)
            .withLabelsFrom(ProductArea.BRAND_PORTAL_SEARCH)
            .withLabels(
                Coalesced.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.CRITICAL,
            )
            .hasCountOf(2)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `tags metrics with the claim's origin`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "other").encode()),
            origin = TestPostTransactionWorkOrigin.OTHER_TEST,
        )

        createWorker().pollBucket(0)

        assertClaimOutcome(ClaimOutcome.Result.SUCCEEDED, origin = TestPostTransactionWorkOrigin.OTHER_TEST.label)
    }

    @Test
    fun `reports a claim without an origin as unknown`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "legacy").encode()),
        )
        val legacyStore = object : PostTransactionWorkStore by store {
            override fun claimDue(
                connection: Connection,
                request: PostTransactionWorkClaimRequest,
            ): List<PostTransactionWorkClaim> {
                return store.claimDue(connection, request).map { claim -> claim.copy(origin = null) }
            }
        }

        createWorker(store = legacyStore).pollBucket(0)

        assertThat(handledPayloads.map { it.testParameter }).containsExactly("legacy")
        assertClaimOutcome(ClaimOutcome.Result.SUCCEEDED, origin = "unknown")
    }

    @Test
    fun `pollBucket does nothing when no work is due`() {
        val worker = createWorker()

        worker.pollBucket(0)

        assertThat(handledPayloads).isEmpty()
    }

    @Test
    fun `pollBucket reclaims an expired claim and processes it without consuming retry budget`() {
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "abandoned").encode()),
        )
        // A prior worker claimed the row but died before writing an outcome.
        val priorClaim = tester.claimDue(
            queueName = "test_queue",
            claimBucket = 0,
            now = clock.currentDateTime(),
            claimExpiresAt = clock.currentDateTime().plusMinutes(2),
        ).single()
        assertThat(priorClaim.key).isEqualTo(key)

        // Advance past the claim expiry so the row is eligible for reclaim.
        clock.advance(3.minutes.inWholeMilliseconds)
        createWorker().pollBucket(0)

        assertThat(handledPayloads.map { it.testParameter }).containsExactly("abandoned")
        tester.assertWork(key) {
            hasState(PostTransactionWorkState.SUCCEEDED)
            hasAttemptCount(0)
            // Reclaim advanced the lifetime count, and a successful outcome does not reset it.
            hasReclaimCount(1)
        }
        assertThatMetric(Reclaim)
            .withLabels(
                Reclaim.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                Reclaim.Labels.OUTCOME withValue Reclaim.Outcome.RECLAIMED,
            )
            .hasCountOf(1)
    }

    @Test
    fun `pollBucket force-dead-letters a row whose next reclaim would reach the threshold`() {
        val thresholdConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest>(),
            maxReclaimCycles = 2,
            priority = PostTransactionWorkPriority.CRITICAL,
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "poison").encode()),
        )
        // A prior worker claimed the row and it expired without an outcome...
        tester.claimDue(
            queueName = "test_queue",
            claimBucket = 0,
            now = clock.currentDateTime(),
            claimExpiresAt = clock.currentDateTime().minusMinutes(1),
        ).single()
        // ...and it was already reclaimed once without an outcome, so the next reclaim would reach the threshold.
        tester.reclaimExpired(
            queueName = "test_queue",
            claimBucket = 0,
            now = clock.currentDateTime(),
            claimExpiresAt = clock.currentDateTime().minusMinutes(1),
            maxReclaimCycles = 2,
        )

        createWorker(config = thresholdConfig).pollBucket(0)

        // The poison row is dead-lettered at reclaim time and never handed to the handler.
        assertThat(handledPayloads).isEmpty()
        tester.assertWork(key) {
            hasState(PostTransactionWorkState.DEAD_LETTERED)
            hasReclaimCount(1)
            hasAttemptCount(0)
            hasLastError(REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR)
        }
        assertThatMetric(Reclaim)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                Reclaim.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.CRITICAL,
                Reclaim.Labels.OUTCOME withValue Reclaim.Outcome.FORCE_DEAD_LETTERED,
            )
            .hasCountOf(1)
    }

    @Test
    fun `pollBucket does not reclaim a claim that has not expired`() {
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "still-owned").encode()),
        )
        tester.claimDue(
            queueName = "test_queue",
            claimBucket = 0,
            now = clock.currentDateTime(),
            claimExpiresAt = clock.currentDateTime().plusMinutes(10),
        )

        createWorker().pollBucket(0)

        assertThat(handledPayloads).isEmpty()
        tester.assertWork(key) {
            hasState(PostTransactionWorkState.CLAIMED)
        }
    }

    @Test
    fun `pollBucket shares one claimBatchSize budget across reclaim and due passes`() {
        val cappedConfig = config.copy(claimBatchSize = 2)
        // Two rows claimed by a dead worker and now expired (reclaimable).
        repeat(2) { i ->
            tester.insertPending(
                queueName = "test_queue",
                claimBucket = 0,
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "reclaim-$i").encode()),
            )
            tester.claimDue(
                queueName = "test_queue",
                claimBucket = 0,
                now = clock.currentDateTime(),
                claimExpiresAt = clock.currentDateTime().plusMinutes(2),
            )
        }
        // Two fresh due rows in the same bucket.
        repeat(2) { i ->
            tester.insertPending(
                queueName = "test_queue",
                claimBucket = 0,
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "due-$i").encode()),
            )
        }

        clock.advance(3.minutes.inWholeMilliseconds)
        createWorker(config = cappedConfig).pollBucket(0)

        // Reclaim runs first and consumes the whole batch budget (2), so due work is left for the
        // next cycle -- one poll never exceeds claimBatchSize across both passes.
        assertThat(handledPayloads.map { it.testParameter })
            .containsExactlyInAnyOrder("reclaim-0", "reclaim-1")
    }

    @Test
    fun `handler failure with retry budget writes retry_wait with incremented attempt count`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw RuntimeException("boom") },
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "fail").encode()),
        )
        val worker = createWorker(config = failConfig)

        worker.pollBucket(0)

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.RETRY_WAIT)
            hasAttemptCount(1)
        }
        assertClaimOutcome(ClaimOutcome.Result.RETRY_SCHEDULED)
    }

    @Test
    fun `handler failure exhausting retry budget writes dead_lettered`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw RuntimeException("boom") },
            maxAttempts = 1,
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "dead").encode()),
        )
        val worker = createWorker(config = failConfig)

        worker.pollBucket(0)

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.DEAD_LETTERED)
            hasAttemptCount(1)
        }
        assertClaimOutcome(ClaimOutcome.Result.DEAD_LETTERED)
    }

    @Test
    fun `pollBucket records a handle span per claim tagged with the queue and outcome`() {
        val tracer = MockTracer()
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "traced").encode()),
        )

        createWorker(tracer = tracer).pollBucket(0)

        val span = tracer.finishedSpans().single()
        assertThat(span.operationName()).isEqualTo("post_transaction_work.handle")
        assertThat(span.tags())
            .containsEntry("post_transaction_work.queue", "test_queue")
            .containsEntry("post_transaction_work.outcome", "succeeded")
        assertThat(span.tags()).doesNotContainKey("error")
    }

    @Test
    fun `handle span and logs are attributed to the queue's owner and priority`() {
        val tracer = MockTracer()
        val ownedConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest>(),
            priority = PostTransactionWorkPriority.CRITICAL,
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "owned").encode()),
        )

        createWorker(config = ownedConfig, tracer = tracer).pollBucket(0)

        assertThat(tracer.finishedSpans().single().tags())
            .containsAllEntriesOf(ProductAreaTagProvider.of(ProductArea.COCKROACH_DB).tags)
            .containsEntry("post_transaction_work.priority", "CRITICAL")
    }

    @Test
    fun `pollBucket marks the handle span errored when the work is dead-lettered`() {
        val tracer = MockTracer()
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw RuntimeException("boom") },
            maxAttempts = 1,
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "dead").encode()),
        )

        createWorker(config = failConfig, tracer = tracer).pollBucket(0)

        val span = tracer.finishedSpans().single()
        assertThat(span.tags())
            .containsEntry("post_transaction_work.outcome", "dead_lettered")
            .containsEntry("error", true)
            .containsEntry("error.type", "java.lang.RuntimeException")
    }

    @Test
    fun `pollBucket marks the handle span errored when a failed handler will be retried`() {
        val tracer = MockTracer()
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw RuntimeException("boom") },
            maxAttempts = 3,
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "retry").encode()),
        )

        createWorker(config = failConfig, tracer = tracer).pollBucket(0)

        val span = tracer.finishedSpans().single()
        assertThat(span.tags())
            .containsEntry("post_transaction_work.outcome", "retry_scheduled")
            .containsEntry("error", true)
            .containsEntry("error.type", "java.lang.RuntimeException")
    }

    @Test
    fun `pollBucket processes multiple claimed rows in one batch`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "first").encode()),
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "second").encode()),
        )
        val worker = createWorker()

        worker.pollBucket(0)

        assertThat(handledPayloads.map { it.testParameter }).containsExactlyInAnyOrder("first", "second")
    }

    @Test
    fun `runOnce runs a subject-unit-of-work batch's handlers concurrently`() {
        // Each handler waits at the barrier for all three; if the batch ran serially the first would
        // block until it timed out, so all three succeeding proves the batch runs in parallel. Distinct
        // subjects under subjectIsUnitOfWork survive coalescing and all get claimed into one batch.
        val barrier = CyclicBarrier(3)
        val concurrentConfig = config.copy(
            subjectIsUnitOfWork = true,
            handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
                barrier.await(5, TimeUnit.SECONDS)
                handledPayloads.add(payload)
            },
        )
        repeat(3) { i ->
            tester.insertPending(
                queueName = "test_queue",
                claimBucket = 0,
                subject = "concurrent-$i",
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "concurrent-$i").encode()),
            )
        }

        createWorker(config = concurrentConfig, faireExecutors = realFaireExecutors).runOnce(
            dynamicConfig = PostTransactionWorkDynamicConfig(claimLeases = 2, maxHandlerConcurrency = 3),
            ownedLeaseIndices = listOf(0),
        )

        assertThat(handledPayloads.map { it.testParameter })
            .containsExactlyInAnyOrder("concurrent-0", "concurrent-1", "concurrent-2")
    }

    @Test
    fun `handler concurrency resizes between poll cycles`() {
        // One reused worker across two cycles, so the pool must resize in place rather than size once at startup.
        // Cycle 1 requests 2 against a 3-party barrier: only two handlers run, none rendezvous, and the rows retry.
        // Cycle 2 requests a value above claimBatchSize, which clamps to the batch size (3); a fresh 3-party barrier
        // then rendezvous, proving the same pool grew. Shrink-before-grow keeps the pool's live thread count an exact
        // upper bound each cycle, so neither assertion races a thread left over from the other.
        val barrier = AtomicReference(CyclicBarrier(3))
        val resizingConfig = config.copy(
            subjectIsUnitOfWork = true,
            claimBatchSize = 3,
            handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
                barrier.get().await(2, TimeUnit.SECONDS)
                handledPayloads.add(payload)
            },
        )
        val worker = createWorker(config = resizingConfig, faireExecutors = realFaireExecutors)

        val cappedKeys = (0 until 3).map { i ->
            tester.insertPending(
                queueName = "test_queue",
                claimBucket = 0,
                subject = "capped-$i",
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "capped-$i").encode()),
            )
        }
        worker.runOnce(
            dynamicConfig = PostTransactionWorkDynamicConfig(claimLeases = 2, maxHandlerConcurrency = 2),
            ownedLeaseIndices = listOf(0),
        )
        assertThat(handledPayloads).isEmpty()
        for (key in cappedKeys) {
            tester.assertWork(key) { hasState(PostTransactionWorkState.RETRY_WAIT) }
        }

        barrier.set(CyclicBarrier(3))
        repeat(3) { i ->
            tester.insertPending(
                queueName = "test_queue",
                claimBucket = 0,
                subject = "grow-$i",
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "grow-$i").encode()),
            )
        }
        worker.runOnce(
            dynamicConfig = PostTransactionWorkDynamicConfig(claimLeases = 2, maxHandlerConcurrency = 50),
            ownedLeaseIndices = listOf(0),
        )
        assertThat(handledPayloads.map { it.testParameter })
            .containsExactlyInAnyOrder("grow-0", "grow-1", "grow-2")
    }

    @Test
    fun `handler concurrency below one is clamped to serial`() {
        // A dynamic concurrency of 0 would be an invalid (zero-thread) pool if applied directly. The worker
        // clamps it to 1 and runs the batch serially; both subjects being handled proves the clamp keeps the
        // worker running instead of throwing on a zero-sized pool.
        val serialConfig = config.copy(subjectIsUnitOfWork = true)
        repeat(2) { i ->
            tester.insertPending(
                queueName = "test_queue",
                claimBucket = 0,
                subject = "serial-$i",
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "serial-$i").encode()),
            )
        }

        createWorker(config = serialConfig, faireExecutors = realFaireExecutors).runOnce(
            dynamicConfig = PostTransactionWorkDynamicConfig(claimLeases = 2, maxHandlerConcurrency = 0),
            ownedLeaseIndices = listOf(0),
        )

        assertThat(handledPayloads.map { it.testParameter })
            .containsExactlyInAnyOrder("serial-0", "serial-1")
    }

    @Test
    fun `corrupt payload is dead-lettered immediately regardless of retry budget`() {
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(byteArrayOf(0xFF.toByte(), 0x00)),
        )
        val worker = createWorker()

        worker.pollBucket(0)

        assertThat(handledPayloads).isEmpty()
        tester.assertWork(key) {
            hasState(PostTransactionWorkState.DEAD_LETTERED)
        }
    }

    @Test
    fun `retry_wait uses initial backoff on first failure`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw RuntimeException("boom") },
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "retry").encode()),
        )
        val worker = createWorker(config = failConfig)

        worker.pollBucket(0)

        val item = tester.get(key)!!
        val backoffMillis = item.nextAttemptAt.millis - clock.currentTimeMillis()
        assertThat(backoffMillis).isEqualTo(failConfig.initialBackoff.inWholeMilliseconds)
    }

    @Test
    fun `failed work recovers after clock advances past backoff`() {
        var callCount = 0
        val failOnceConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
                if (++callCount == 1) throw RuntimeException("transient")
                handledPayloads.add(payload)
            },
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "recoverable").encode()),
        )
        val worker = createWorker(config = failOnceConfig)

        worker.pollBucket(0)
        tester.assertWork(key) {
            hasState(PostTransactionWorkState.RETRY_WAIT)
            hasAttemptCount(1)
        }

        clock.advance(failOnceConfig.initialBackoff.inWholeMilliseconds)
        worker.pollBucket(0)

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.SUCCEEDED)
        }
        assertThat(handledPayloads).hasSize(1)
        assertThat(handledPayloads.single().testParameter).isEqualTo("recoverable")
    }

    @Test
    fun `exponential backoff doubles on successive failures`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw RuntimeException("boom") },
            initialBackoff = 10.seconds,
            maxBackoff = 15.minutes,
            maxAttempts = 5,
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "backoff").encode()),
        )
        val worker = createWorker(config = failConfig)

        worker.pollBucket(0)
        val firstBackoff = tester.get(key)!!.nextAttemptAt.millis - clock.currentTimeMillis()

        clock.advance(firstBackoff)
        worker.pollBucket(0)
        val secondBackoff = tester.get(key)!!.nextAttemptAt.millis - clock.currentTimeMillis()

        assertThat(firstBackoff).isEqualTo(10_000L)
        assertThat(secondBackoff).isEqualTo(20_000L)
    }

    @Test
    fun `exponential backoff is capped at maxBackoff`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw RuntimeException("boom") },
            initialBackoff = 10.seconds,
            maxBackoff = 25.seconds,
            maxAttempts = 10,
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "capped").encode()),
        )
        val worker = createWorker(config = failConfig)

        val backoffs = mutableListOf<Long>()
        repeat(4) {
            worker.pollBucket(0)
            val item = tester.get(key)!!
            val backoff = item.nextAttemptAt.millis - clock.currentTimeMillis()
            backoffs.add(backoff)
            clock.advance(backoff)
        }

        assertThat(backoffs).containsExactly(10_000L, 20_000L, 25_000L, 25_000L)
    }

    @Test
    fun `handler failure preserves error details on retry_wait`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw IllegalStateException("bad state") },
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "err").encode()),
        )
        val worker = createWorker(config = failConfig)

        worker.pollBucket(0)

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.RETRY_WAIT)
            hasLastError(
                PostTransactionWorkError(
                    message = "bad state",
                    type = "java.lang.IllegalStateException",
                ),
            )
        }
    }

    @Test
    fun `handler failure preserves error details on dead_lettered`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw IllegalArgumentException("invalid input") },
            maxAttempts = 1,
        )
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "err").encode()),
        )
        val worker = createWorker(config = failConfig)

        worker.pollBucket(0)

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.DEAD_LETTERED)
            hasLastError(
                PostTransactionWorkError(
                    message = "invalid input",
                    type = "java.lang.IllegalArgumentException",
                ),
            )
        }
    }

    @Test
    fun `runOnce polls buckets across multiple owned leases`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "lease0-bucket0").encode()),
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 1,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "lease1-bucket1").encode()),
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 2,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "lease0-bucket2").encode()),
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 3,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "lease1-bucket3").encode()),
        )
        val worker = createWorker()

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        assertThat(handledPayloads.map { it.testParameter })
            .containsExactlyInAnyOrder("lease0-bucket0", "lease1-bucket1", "lease0-bucket2", "lease1-bucket3")
    }

    @Test
    fun `row isolation - handler failure on one row does not prevent processing the next`() {
        val failFirstConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
                if (payload.testParameter == "first") throw RuntimeException("first fails")
                handledPayloads.add(payload)
            },
        )
        val key1 = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "first").encode()),
        )
        val key2 = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "second").encode()),
        )
        val worker = createWorker(config = failFirstConfig)

        worker.pollBucket(0)

        tester.assertWork(key1) { hasState(PostTransactionWorkState.RETRY_WAIT) }
        tester.assertWork(key2) { hasState(PostTransactionWorkState.SUCCEEDED) }
        assertThat(handledPayloads).hasSize(1)
    }

    @Test
    fun `bucket isolation - failure polling one bucket does not prevent polling the next`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 2,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket2").encode()),
        )
        val failingStore = object : PostTransactionWorkStore by store {
            override fun claimDue(
                connection: Connection,
                request: PostTransactionWorkClaimRequest,
            ): List<PostTransactionWorkClaim> {
                if (request.claimBucket == 0L) throw RuntimeException("bucket 0 broken")
                return store.claimDue(connection, request)
            }
        }
        val worker = createWorker(store = failingStore)
        val successfullyPolledLeases = mutableListOf<Int>()

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0)) {
            successfullyPolledLeases.add(it)
        }

        assertThat(successfullyPolledLeases).containsExactly(0)
        assertThat(handledPayloads.map { it.testParameter }).containsExactly("bucket2")
        assertThatMetric(Poll)
            .withLabels(Poll.Labels.QUEUE_NAME withValue "test_queue", Poll.Labels.RESULT withValue Poll.Result.FAILED)
            .hasCountOf(1)
        assertThatMetric(Poll)
            .withLabels(
                Poll.Labels.QUEUE_NAME withValue "test_queue",
                Poll.Labels.RESULT withValue Poll.Result.SUCCEEDED,
            )
            .hasCountOf(1)
    }

    @Test
    fun `stale claim on outcome write-back does not crash the worker`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "stale").encode()),
        )
        val staleStore = object : PostTransactionWorkStore by store {
            override fun writeOutcome(
                connection: Connection,
                claim: PostTransactionWorkClaim,
                outcome: PostTransactionWorkOutcome,
            ) {
                throw PostTransactionWorkStaleClaimException(claim)
            }
        }
        val worker = createWorker(store = staleStore)

        worker.pollBucket(0)

        assertThat(handledPayloads.map { it.testParameter }).containsExactly("stale")
        assertClaimOutcome(ClaimOutcome.Result.CLAIM_LOST)
    }

    @Test
    fun `a failed outcome write is counted and leaves the row claimed for reclaim`() {
        val key = tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "unrecorded").encode()),
        )
        val failingStore = object : PostTransactionWorkStore by store {
            override fun writeOutcome(
                connection: Connection,
                claim: PostTransactionWorkClaim,
                outcome: PostTransactionWorkOutcome,
            ) {
                throw RuntimeException("database unavailable")
            }
        }
        val worker = createWorker(store = failingStore)

        worker.pollBucket(0)

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.CLAIMED)
        }
        assertClaimOutcome(ClaimOutcome.Result.WRITE_FAILED)
    }

    @Test
    fun `runOnce maps buckets using the current claim lease count`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket0").encode()),
        )
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 2,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket2").encode()),
        )
        // claimBuckets=4. With claimLeases=4, lease index 0 owns only bucket 0 (0 step 4), not bucket 2.
        val worker = createWorker()

        worker.runOnce(
            dynamicConfig = PostTransactionWorkDynamicConfig(claimLeases = 4),
            ownedLeaseIndices = listOf(0),
        )

        assertThat(handledPayloads.map { it.testParameter }).containsExactly("bucket0")
    }

    @Test
    fun `runOnce skips owned lease indices outside the current claim lease count`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 3,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket3").encode()),
        )
        // Lease index 3 is stale after a downsize to 2 leases; it must be skipped, not throw.
        val worker = createWorker()

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(3))

        assertThat(handledPayloads).isEmpty()
    }

    @Test
    fun `runOnce with no owned leases is a no-op`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "orphaned").encode()),
        )
        val worker = createWorker()

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf())

        assertThat(handledPayloads).isEmpty()
        assertLeaseCoverage(claimLeases = 2, ownedLeases = 0)
        assertThatMetric(PollCycleDuration)
            .withLabels(PollCycleDuration.Labels.QUEUE_NAME withValue "test_queue")
            .recordedNoMetrics()
    }

    @Test
    fun `runOnce reports lease coverage and times the cycle when it owns buckets`() {
        val worker = createWorker()

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 3))

        assertLeaseCoverage(claimLeases = 2, ownedLeases = 1)
        assertThatMetric(PollCycleDuration)
            .withLabels(PollCycleDuration.Labels.QUEUE_NAME withValue "test_queue")
            .hasCountOf(1L)
    }

    private fun assertClaimOutcome(
        result: ClaimOutcome.Result,
        origin: String = TestPostTransactionWorkOrigin.TEST.label,
        claimant: Claimant = Claimant.OWNER,
    ) {
        assertThatMetric(ClaimOutcome)
            .withLabels(
                ClaimOutcome.Labels.QUEUE_NAME withValue "test_queue",
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                ClaimOutcome.Labels.ORIGIN withValue origin,
                ClaimOutcome.Labels.CLAIMANT withValue claimant,
                ClaimOutcome.Labels.OUTCOME withValue result,
            )
            .hasCountOf(1)
    }

    private fun assertLeaseCoverage(claimLeases: Int, ownedLeases: Int) {
        assertThatMetric(ClaimLeases)
            .withLabels(ClaimLeases.Labels.QUEUE_NAME withValue "test_queue")
            .hasValueOf(claimLeases)
        assertThatMetric(OwnedLeases)
            .withLabels(OwnedLeases.Labels.QUEUE_NAME withValue "test_queue")
            .hasValueOf(ownedLeases)
    }

    private fun createWorker(
        config: PostTransactionWorkQueueConfig<TestRequest> = this.config,
        store: PostTransactionWorkStore = this.store,
        faireExecutors: FaireExecutors = MinimalFaireExecutors(),
        tracer: Tracer = MockTracer(),
    ): Worker<TestRequest> {
        val worker = Worker(
            config = config,
            store = store,
            connectionScope = object : ConnectionScope {
                override fun <T> execute(block: (Connection) -> T): T = block(UNUSED_CONNECTION)
            },
            clock = clock,
            tracer = tracer,
            faireExecutors = faireExecutors,
        )
        createdWorkers.add(worker)
        return worker
    }
}
