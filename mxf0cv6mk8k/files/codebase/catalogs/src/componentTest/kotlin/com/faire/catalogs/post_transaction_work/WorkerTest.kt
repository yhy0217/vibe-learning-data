package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.TestDb
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ClaimOutcome
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Claimant
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Coalesced
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.DeadLetter
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.PickupLatency
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.ProcessingLatency
import com.faire.core.env.FakeEnvModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.executors.MinimalFaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.metrics.NoOpMetricsModule
import com.faire.proto.data.TestRequest
import com.google.inject.Guice
import io.opentracing.mock.MockTracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.COCKROACH_DB)
internal class WorkerTest {
    companion object {
        @JvmField
        @RegisterExtension
        val db = TestDb.create()
    }

    private val store = createPostTransactionWorkStore()
    private val clock = TestClock(PostTransactionWorkStoreTester.DEFAULT_NOW)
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
        queueName = "worker_component_test",
        payloadAdapter = TestRequest.ADAPTER,
        handler = handler,
        owningProductArea = ProductArea.COCKROACH_DB,
        dynamicConfigProvider = { dynamicConfig },
        shardSpace = PostTransactionWorkShardSpace(claimBuckets = 4),
        maxAttempts = 3,
        initialBackoff = 10.seconds,
    )

    private val payloadValidation = TestPostTransactionWorkPayloadValidation.create()
    private val publisher = createPostTransactionWorkPublisher(store, clock, config, payloadValidation)

    private val connectionScope = object : ConnectionScope {
        override fun <T> execute(block: (java.sql.Connection) -> T): T =
            db.withConnection(block)
    }

    private val tester = PostTransactionWorkStoreTester(
        store = store,
        connectionScope = connectionScope,
    )

    @BeforeEach
    fun setUp() {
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
    fun `publish and process - handler receives deserialized payload and row becomes succeeded`() {
        val payload = TestRequest(testParameter = "reindex-product")
        val key = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_123",
                payload = payload,
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }

        createWorker().runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        assertThat(handledPayloads).hasSize(1)
        assertThat(handledPayloads.single()).isEqualTo(payload)
        tester.assertSucceeded(key)
    }

    @Test
    fun `handler failure retries and succeeds on next poll`() {
        var callCount = 0
        val failOnceConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
                if (++callCount == 1) throw RuntimeException("transient")
                handledPayloads.add(payload)
            },
        )
        val payload = TestRequest(testParameter = "retry-me")
        val key = db.inTransaction { session ->
            createPostTransactionWorkPublisher(store, clock, failOnceConfig, payloadValidation)
                .publishWork(session = session, payload = payload, origin = TestPostTransactionWorkOrigin.TEST)
        }
        val worker = createWorker(config = failOnceConfig)

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.RETRY_WAIT)
            hasAttemptCount(1)
        }
        assertThat(handledPayloads).isEmpty()

        clock.advance(failOnceConfig.initialBackoff.inWholeMilliseconds)
        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.SUCCEEDED)
        }
        assertThat(handledPayloads).hasSize(1)
        assertThat(handledPayloads.single()).isEqualTo(payload)
    }

    @Test
    fun `handler failure exhausts retries and dead-letters with error details`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw IllegalStateException("permanent failure") },
            maxAttempts = 2,
            initialBackoff = 1.seconds,
        )
        val key = db.inTransaction { session ->
            createPostTransactionWorkPublisher(store, clock, failConfig, payloadValidation)
                .publishWork(
                    session = session,
                    payload = TestRequest(testParameter = "doomed"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
        }
        val worker = createWorker(config = failConfig)

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))
        tester.assertWork(key) {
            hasState(PostTransactionWorkState.RETRY_WAIT)
            hasAttemptCount(1)
        }

        clock.advance(failConfig.initialBackoff.inWholeMilliseconds)
        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        tester.assertWork(key) {
            hasState(PostTransactionWorkState.DEAD_LETTERED)
            hasAttemptCount(2)
            hasLastError(
                PostTransactionWorkError(
                    message = "permanent failure",
                    type = "java.lang.IllegalStateException",
                ),
            )
        }
        assertThatMetric(ProcessingLatency)
            .withLabels(
                ProcessingLatency.Labels.QUEUE_NAME withValue failConfig.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                ProcessingLatency.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                ProcessingLatency.Labels.SUCCESS withValue false,
            )
            .hasCountOf(2L)
        assertThatMetric(DeadLetter)
            .withLabels(
                DeadLetter.Labels.QUEUE_NAME withValue failConfig.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                DeadLetter.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                DeadLetter.Labels.REASON withValue DeadLetter.Reason.MAX_ATTEMPTS,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records pickup and processing latency for a claimed due item`() {
        val key = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_latency",
                payload = TestRequest(testParameter = "measure-me"),
                origin = TestPostTransactionWorkOrigin.OTHER_TEST,
            )
        }
        // The row became due at publish time; advance so the wait until claim is a known non-zero value.
        clock.advance(30.seconds.inWholeMilliseconds)

        createWorker().runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        tester.assertSucceeded(key)
        assertThatMetric(PickupLatency)
            .withLabels(
                PickupLatency.Labels.QUEUE_NAME withValue config.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                PickupLatency.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.OTHER_TEST.label,
                PickupLatency.Labels.CLAIMANT withValue Claimant.OWNER,
            )
            .hasMaxValueOf(30.seconds.inWholeMilliseconds)
        assertThatMetric(ProcessingLatency)
            .withLabels(
                ProcessingLatency.Labels.QUEUE_NAME withValue config.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                ProcessingLatency.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.OTHER_TEST.label,
                ProcessingLatency.Labels.SUCCESS withValue true,
            )
            .hasCountOf(1L)
    }

    @Test
    fun `tags processing latency as failed and records no dead-letter on a retryable handler failure`() {
        val failConfig = config.copy(
            handler = FakePostTransactionWorkHandler<TestRequest> { throw RuntimeException("transient") },
        )
        db.inTransaction { session ->
            createPostTransactionWorkPublisher(store, clock, failConfig, payloadValidation)
                .publishWork(
                    session = session,
                    payload = TestRequest(testParameter = "retry-me"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
        }

        createWorker(config = failConfig).runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        assertThatMetric(ProcessingLatency)
            .withLabels(
                ProcessingLatency.Labels.QUEUE_NAME withValue failConfig.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                ProcessingLatency.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                ProcessingLatency.Labels.SUCCESS withValue false,
            )
            .hasCountOf(1L)
        assertThatMetric(DeadLetter)
            .withLabels(
                DeadLetter.Labels.QUEUE_NAME withValue failConfig.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                DeadLetter.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                DeadLetter.Labels.REASON withValue DeadLetter.Reason.MAX_ATTEMPTS,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `dead-letters an undecodable payload and counts it as a decode failure`() {
        val key = tester.insertPending(
            queueName = config.queueName,
            claimBucket = 0L,
            payload = PostTransactionWorkPayload.of(byteArrayOf(0xFF.toByte())),
            nextAttemptAt = clock.currentDateTime(),
        )

        createWorker().runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        tester.assertWorkState(
            reason = "An undecodable payload can never succeed, so it dead-letters on first claim",
            key = key,
            expectedState = PostTransactionWorkState.DEAD_LETTERED,
        )
        assertThat(handledPayloads).isEmpty()
        assertThatMetric(DeadLetter)
            .withLabels(
                DeadLetter.Labels.QUEUE_NAME withValue config.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                DeadLetter.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                DeadLetter.Labels.REASON withValue DeadLetter.Reason.DECODE_FAILURE,
            )
            .hasCountOf(1)
    }

    @Test
    fun `multiple published items are processed in one poll`() {
        val keys = (1..3).map { i ->
            db.inTransaction { session ->
                publisher.publishEntityWork(
                    session = session,
                    subject = "product_$i",
                    payload = TestRequest(testParameter = "item-$i"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
            }
        }

        createWorker().runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        assertThat(handledPayloads.map { it.testParameter })
            .containsExactlyInAnyOrder("item-1", "item-2", "item-3")
        for (key in keys) { tester.assertSucceeded(key) }
    }

    @Test
    fun `same-subject rows all process when coalescing is off (the default)`() {
        val keys = (1..3).map { i ->
            db.inTransaction { session ->
                publisher.publishEntityWork(
                    session = session,
                    subject = "product_shared",
                    payload = TestRequest(testParameter = "item-$i"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
            }
        }

        createWorker().runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        assertThat(handledPayloads.map { it.testParameter })
            .describedAs("With subjectIsUnitOfWork off, every same-subject row is processed, not just the newest")
            .containsExactlyInAnyOrder("item-1", "item-2", "item-3")
        for (key in keys) { tester.assertSucceeded(key) }
    }

    @Test
    fun `coalescing config deletes duplicate work for a subject and processes only the survivor`() {
        val coalescingConfig = config.copy(
            owningProductArea = ProductArea.BRAND_PORTAL_SEARCH,
            subjectIsUnitOfWork = true,
        )
        val payload = TestRequest(testParameter = "reindex-product")
        val keys = (1..3).map {
            db.inTransaction { session ->
                createPostTransactionWorkPublisher(store, clock, coalescingConfig, payloadValidation)
                    .publishEntityWork(
                        session = session,
                        subject = "product_coalesce",
                        payload = payload,
                        origin = TestPostTransactionWorkOrigin.TEST,
                    )
            }
        }

        createWorker(config = coalescingConfig, faireExecutors = realFaireExecutors)
            .runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0, 1))

        assertThat(handledPayloads)
            .describedAs("Only the surviving duplicate should be handled")
            .containsExactly(payload)
        val survivors = keys.filter { tester.get(it) != null }
        assertThat(survivors)
            .describedAs("Exactly one duplicate should remain; the rest are deleted by coalescing. Survivors=$survivors")
            .hasSize(1)
        tester.assertWorkState(
            reason = "The surviving duplicate should be processed to success",
            key = survivors.single(),
            expectedState = PostTransactionWorkState.SUCCEEDED,
        )
        assertThatMetric(Coalesced)
            .withLabelsFrom(ProductArea.BRAND_PORTAL_SEARCH)
            .withLabels(
                Coalesced.Labels.QUEUE_NAME withValue coalescingConfig.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
            )
            .hasCountOf(2)
    }

    @Test
    fun `serialize by subject leaves a new record for an in-flight subject unprocessed`() {
        val serializingConfig = config.copy(subjectIsUnitOfWork = true)
        val subject = "product_serialize"
        // The first record is claimed and still in flight (its claim has not expired).
        val firstKey = db.inTransaction { session ->
            createPostTransactionWorkPublisher(store, clock, serializingConfig, payloadValidation)
                .publishEntityWork(
                    session = session,
                    subject = subject,
                    payload = TestRequest(testParameter = "first"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
        }
        tester.claimDue(
            queueName = serializingConfig.queueName,
            claimBucket = firstKey.claimBucket,
            now = clock.currentDateTime(),
            claimExpiresAt = clock.currentDateTime().plusMinutes(2),
            subjectIsUnitOfWork = true,
        )
        // A second record for the same subject arrives while the first is in flight.
        val secondKey = db.inTransaction { session ->
            createPostTransactionWorkPublisher(store, clock, serializingConfig, payloadValidation)
                .publishEntityWork(
                    session = session,
                    subject = subject,
                    payload = TestRequest(testParameter = "second"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
        }

        val leaseIndex = (firstKey.claimBucket % dynamicConfig.claimLeases).toInt()
        createWorker(config = serializingConfig, faireExecutors = realFaireExecutors)
            .runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(leaseIndex))

        assertThat(handledPayloads)
            .describedAs("A new record must not be processed while another claim for the subject is in flight")
            .isEmpty()
        tester.assertWorkState(
            reason = "The second same-subject record stays pending until the in-flight claim completes",
            key = secondKey,
            expectedState = PostTransactionWorkState.PENDING,
        )
    }

    @Test
    fun `worker processes only buckets owned by its leases`() {
        val key0 = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_bucket0",
                payload = TestRequest(testParameter = "bucket0"),
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }
        val key1 = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_bucket1",
                payload = TestRequest(testParameter = "bucket1"),
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }
        val key0LeaseIndex = key0.claimBucket % dynamicConfig.claimLeases
        val worker = createWorker()

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(key0LeaseIndex.toInt()))

        tester.assertSucceeded(key0)
        tester.assertWorkState(
            reason = "Work in an unowned bucket should remain pending",
            key = key1,
            expectedState = PostTransactionWorkState.PENDING,
        )
    }

    @Test
    fun `scavengeAllBuckets processes work in every bucket and attributes the claims to the scavenger`() {
        val keys = (0L until 4L).map { bucket ->
            tester.insertPending(
                queueName = config.queueName,
                claimBucket = bucket,
                subject = "product_bucket_$bucket",
                payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "bucket-$bucket").encode()),
                nextAttemptAt = clock.currentDateTime(),
            )
        }

        createWorker(claimant = Claimant.SCAVENGER).scavengeAllBuckets()

        for (key in keys) { tester.assertSucceeded(key) }
        assertThat(handledPayloads.map { it.testParameter })
            .containsExactlyInAnyOrder("bucket-0", "bucket-1", "bucket-2", "bucket-3")
        assertThatMetric(ClaimOutcome)
            .withLabels(
                ClaimOutcome.Labels.QUEUE_NAME withValue config.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.NORMAL,
                ClaimOutcome.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
                ClaimOutcome.Labels.CLAIMANT withValue Claimant.SCAVENGER,
                ClaimOutcome.Labels.OUTCOME withValue ClaimOutcome.Result.SUCCEEDED,
            )
            .hasCountOf(4)
    }

    @Test
    fun `scavengeAllBuckets covers a bucket no lease owner swept`() {
        // Lease 0 owns even buckets (bucket % claimLeases == 0) under claimLeases = 2, so bucket 1 has no owner here.
        val ownedKey = tester.insertPending(
            queueName = config.queueName,
            claimBucket = 0L,
            subject = "owned",
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "owned").encode()),
            nextAttemptAt = clock.currentDateTime(),
        )
        val orphanKey = tester.insertPending(
            queueName = config.queueName,
            claimBucket = 1L,
            subject = "orphan",
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "orphan").encode()),
            nextAttemptAt = clock.currentDateTime(),
        )
        val worker = createWorker()

        worker.runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(0))

        tester.assertSucceeded(ownedKey)
        tester.assertWorkState(
            reason = "bucket 1 has no lease owner, so the owned-lease poll leaves it pending",
            key = orphanKey,
            expectedState = PostTransactionWorkState.PENDING,
        )

        worker.scavengeAllBuckets()

        tester.assertSucceeded(orphanKey)
    }

    @Test
    fun `scavengeAllBuckets with serial dispatch processes and coalesces a subject-keyed queue`() {
        val coalescingConfig = config.copy(subjectIsUnitOfWork = true)
        val payload = TestRequest(testParameter = "reindex")
        val keys = (1..3).map {
            db.inTransaction { session ->
                createPostTransactionWorkPublisher(store, clock, coalescingConfig, payloadValidation)
                    .publishEntityWork(
                        session = session,
                        subject = "product_scavenge_coalesce",
                        payload = payload,
                        origin = TestPostTransactionWorkOrigin.TEST,
                    )
            }
        }

        createWorker(config = coalescingConfig, dispatchInParallel = false).scavengeAllBuckets()

        assertThat(handledPayloads)
            .describedAs("The serial scavenger coalesces duplicates and processes only the survivor")
            .containsExactly(payload)
        val survivors = keys.filter { tester.get(it) != null }
        assertThat(survivors).hasSize(1)
        tester.assertSucceeded(survivors.single())
    }

    @Test
    fun `scavengeAllBuckets skips a subject with a live claim`() {
        val serializingConfig = config.copy(subjectIsUnitOfWork = true)
        val subject = "product_scavenge_serialize"
        val firstKey = db.inTransaction { session ->
            createPostTransactionWorkPublisher(store, clock, serializingConfig, payloadValidation)
                .publishEntityWork(
                    session = session,
                    subject = subject,
                    payload = TestRequest(testParameter = "first"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
        }
        tester.claimDue(
            queueName = serializingConfig.queueName,
            claimBucket = firstKey.claimBucket,
            now = clock.currentDateTime(),
            claimExpiresAt = clock.currentDateTime().plusMinutes(2),
            subjectIsUnitOfWork = true,
        )
        val secondKey = db.inTransaction { session ->
            createPostTransactionWorkPublisher(store, clock, serializingConfig, payloadValidation)
                .publishEntityWork(
                    session = session,
                    subject = subject,
                    payload = TestRequest(testParameter = "second"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
        }

        createWorker(config = serializingConfig, dispatchInParallel = false).scavengeAllBuckets()

        assertThat(handledPayloads)
            .describedAs("the scavenger must not process a subject whose claim is still in flight")
            .isEmpty()
        tester.assertWorkState(
            reason = "the second same-subject record stays pending behind the in-flight claim",
            key = secondKey,
            expectedState = PostTransactionWorkState.PENDING,
        )
    }

    @Test
    fun `reclaims an expired claim abandoned by a dead worker and processes it`() {
        val payload = TestRequest(testParameter = "abandoned")
        val key = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_reclaim",
                payload = payload,
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }
        // A prior worker claimed the row but died before writing an outcome.
        tester.claimDue(
            queueName = config.queueName,
            claimBucket = key.claimBucket,
            now = clock.currentDateTime(),
            claimExpiresAt = clock.currentDateTime().plusMinutes(2),
        )

        // Advance past the claim expiry so the row is eligible for reclaim.
        clock.advance(3.minutes.inWholeMilliseconds)
        val leaseIndex = (key.claimBucket % dynamicConfig.claimLeases).toInt()
        createWorker().runOnce(dynamicConfig = dynamicConfig, ownedLeaseIndices = listOf(leaseIndex))

        assertThat(handledPayloads).containsExactly(payload)
        tester.assertSucceeded(key)
    }

    private fun createWorker(
        config: PostTransactionWorkQueueConfig<TestRequest> = this.config,
        faireExecutors: FaireExecutors = MinimalFaireExecutors(),
        dispatchInParallel: Boolean = true,
        claimant: Claimant = Claimant.OWNER,
    ): Worker<TestRequest> {
        val worker = Worker(
            config = config,
            store = store,
            connectionScope = connectionScope,
            clock = clock,
            tracer = MockTracer(),
            faireExecutors = faireExecutors,
            dispatchInParallel = dispatchInParallel,
            claimant = claimant,
        )
        createdWorkers.add(worker)
        return worker
    }
}
