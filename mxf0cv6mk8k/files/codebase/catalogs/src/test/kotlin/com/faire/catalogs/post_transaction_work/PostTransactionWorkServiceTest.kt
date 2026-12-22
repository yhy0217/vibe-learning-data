package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.OwnerLeaseFirstPollDelay
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.OwnerShutdownDuration
import com.faire.cluster.leasing.Lease
import com.faire.cluster.leasing.LeaseChangedListener
import com.faire.cluster.leasing.LeaseManager
import com.faire.cluster.leasing.LeasePool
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.nanoseconds

private val UNUSED_CONNECTION: java.sql.Connection = java.lang.reflect.Proxy.newProxyInstance(
    java.sql.Connection::class.java.classLoader,
    arrayOf(java.sql.Connection::class.java),
) { _, method, _ ->
    throw UnsupportedOperationException("Unused connection: ${method.name}")
} as java.sql.Connection

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkServiceTest {
    private lateinit var store: FakePostTransactionWorkStore
    private lateinit var tester: PostTransactionWorkStoreTester
    private lateinit var clock: TestClock
    private lateinit var leaseManager: TrackingLeaseManager

    private val handledPayloads = mutableListOf<TestRequest>()
    private lateinit var payloadLatch: CountDownLatch

    private val handler = FakePostTransactionWorkHandler<TestRequest> { payload ->
        synchronized(handledPayloads) { handledPayloads.add(payload) }
        payloadLatch.countDown()
    }

    private val config = PostTransactionWorkQueueConfig(
        queueName = "test_queue",
        payloadAdapter = TestRequest.ADAPTER,
        handler = handler,
        owningProductArea = ProductArea.COCKROACH_DB,
        dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 2) },
        shardSpace = PostTransactionWorkShardSpace(claimBuckets = 4),
        maxAttempts = 3,
    )

    @BeforeEach
    fun setUp() {
        store = FakePostTransactionWorkStore()
        tester = PostTransactionWorkStoreTester(store)
        clock = TestClock(PostTransactionWorkStoreTester.DEFAULT_NOW)
        leaseManager = TrackingLeaseManager()
        handledPayloads.clear()
        payloadLatch = CountDownLatch(1)
    }

    @Test
    fun `startService creates a lease pool per queue config`() {
        val service = createService(setOf(config))
        service.startService()

        assertThat(leaseManager.createdPools).hasSize(1)
        assertThat(leaseManager.createdPools[0].domain).isEqualTo("durable-work:test_queue")
        assertThat(leaseManager.createdPools[0].size).isEqualTo(2)

        service.stopService()
    }

    @Test
    fun `startService creates independent pools for multiple configs`() {
        val secondConfig = PostTransactionWorkQueueConfig(
            queueName = "second_queue",
            payloadAdapter = TestRequest.ADAPTER,
            handler = handler,
            owningProductArea = ProductArea.COCKROACH_DB,
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 3) },
            shardSpace = PostTransactionWorkShardSpace(claimBuckets = 6),
            maxAttempts = 5,
        )

        val service = createService(setOf(config, secondConfig))
        service.startService()

        assertThat(leaseManager.createdPools).hasSize(2)
        val domains = leaseManager.createdPools.mapToSet { it.domain }
        assertThat(domains).containsExactlyInAnyOrder(
            "durable-work:test_queue",
            "durable-work:second_queue",
        )

        service.stopService()
    }

    @Test
    fun `stopService releases all lease pools and times each queue separately`() {
        val firstQueue = config.copy(pollInterval = 1.nanoseconds)
        val secondQueue = firstQueue.copy(queueName = "second_queue")
        val releaseDurationMillis = 500L
        leaseManager = TrackingLeaseManager { pool ->
            if (pool.domain == "durable-work:${firstQueue.queueName}") clock.advance(releaseDurationMillis)
        }
        val service = createService(setOf(firstQueue, secondQueue))

        service.startService()
        service.stopService()

        assertThat(leaseManager.releasedPools.map { it.domain })
            .containsExactly("durable-work:${firstQueue.queueName}", "durable-work:${secondQueue.queueName}")
        assertShutdownDuration(firstQueue.queueName, releaseDurationMillis)
        assertShutdownDuration(secondQueue.queueName, 0)
    }

    private fun assertShutdownDuration(queueName: String, durationMillis: Long) {
        assertThatMetric(OwnerShutdownDuration)
            .withLabels(
                OwnerShutdownDuration.Labels.QUEUE_NAME withValue queueName,
                OwnerShutdownDuration.Labels.POLLER_STOPPED withValue true,
            )
            .hasCountOf(1)
            .hasSumValueOf(durationMillis)
    }

    @Test
    fun `worker does not process work when no leases are owned`() {
        tester.insertPending(
            queueName = "test_queue",
            claimBucket = 0,
            payload = PostTransactionWorkPayload.of(TestRequest(testParameter = "hello").encode()),
        )

        // No leases acquired, so the worker sees no owned buckets.
        val service = createService(setOf(config))
        service.startService()

        // Give the polling thread time to run -- it should not process anything.
        assertThat(payloadLatch.await(200, TimeUnit.MILLISECONDS)).isFalse()
        service.stopService()

        synchronized(handledPayloads) {
            assertThat(handledPayloads).isEmpty()
        }
    }

    @Test
    fun `owned lease index is converted from 1-based to 0-based for bucket mapping`() {
        // claimLeases=2, claimBuckets=4:
        //   0-based index 0 → buckets [0, 2]
        //   0-based index 1 → buckets [1, 3]
        // Acquire 1-based lease index 1 → should map to 0-based index 0 → buckets [0, 2].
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

        val service = createService(setOf(config))
        service.startService()

        // Simulate the lease manager acquiring 1-based lease index 1.
        leaseManager.acquireLease("durable-work:test_queue", leaseIndex = 1)

        assertThat(payloadLatch.await(2, TimeUnit.SECONDS)).isTrue()
        service.stopService()

        synchronized(handledPayloads) {
            // Only bucket 0 should be processed (0-based index 0 owns even buckets).
            assertThat(handledPayloads).hasSize(1)
            assertThat(handledPayloads[0].testParameter).isEqualTo("bucket0")
        }
        assertThatMetric(OwnerLeaseFirstPollDelay)
            .withLabels(OwnerLeaseFirstPollDelay.Labels.QUEUE_NAME withValue config.queueName)
            .hasCountOf(1)
    }

    @Test
    fun `reconcile resizes the lease pool when the provider requests a valid larger count`() {
        val desired = AtomicInteger(2)
        val scalingConfig = config.copy(
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = desired.get()) },
        )
        val service = createService(setOf(scalingConfig))
        service.startService()

        desired.set(4)
        assertThat(leaseManager.resized.await(2, TimeUnit.SECONDS)).isTrue()

        service.stopService()

        assertThat(leaseManager.createdPools.map { it.size }).contains(2, 4)
    }

    @Test
    fun `reconcile ignores a requested claim_leases greater than claim_buckets`() {
        val desired = AtomicInteger(2)
        // config.shardSpace.claimBuckets = 4, so 5 violates the claimBuckets >= claimLeases invariant.
        val scalingConfig = config.copy(
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = desired.get()) },
        )
        val service = createService(setOf(scalingConfig))
        service.startService()

        desired.set(5)
        // An invalid value must never trigger a resize, even after many poll cycles.
        assertThat(leaseManager.resized.await(200, TimeUnit.MILLISECONDS)).isFalse()

        service.stopService()

        assertThat(leaseManager.createdPools.map { it.size }).containsExactly(2)
    }

    @Test
    fun `reconcile retries a resize after a transient failure`() {
        val desired = AtomicInteger(2)
        val scalingConfig = config.copy(
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = desired.get()) },
        )
        // Fail the first resize attempt; the retry fix must re-attempt on the next cycle.
        leaseManager.failNextResizes(1)
        val service = createService(setOf(scalingConfig))
        service.startService()

        desired.set(4)
        assertThat(leaseManager.resized.await(2, TimeUnit.SECONDS)).isTrue()

        service.stopService()

        assertThat(leaseManager.createdPools.map { it.size }).contains(2, 4)
    }

    @Test
    fun `startService clamps an out-of-range initial claim_leases instead of failing`() {
        // config.shardSpace.claimBuckets = 4, so an initial lease count of 5 is out of range and clamps to 4.
        val invalidConfig = config.copy(
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 5) },
        )
        val service = createService(setOf(invalidConfig))

        service.startService()

        assertThat(leaseManager.createdPools).hasSize(1)
        assertThat(leaseManager.createdPools[0].size).isEqualTo(4)

        service.stopService()
    }

    @Test
    fun `startService clamps a non-positive initial claim_leases to one`() {
        val invalidConfig = config.copy(
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 0) },
        )
        val service = createService(setOf(invalidConfig))

        service.startService()

        assertThat(leaseManager.createdPools).hasSize(1)
        assertThat(leaseManager.createdPools[0].size).isEqualTo(1)

        service.stopService()
    }

    @Test
    fun `empty configs set starts and stops cleanly`() {
        val service = createService(setOf())
        service.startService()
        service.stopService()

        assertThat(leaseManager.createdPools).isEmpty()
    }

    private fun createService(
        configs: Set<PostTransactionWorkQueueConfig<*>>,
    ): PostTransactionWorkService {
        return PostTransactionWorkService(
            configs = configs,
            store = store,
            connectionScope = FakeConnectionScope(),
            clock = clock,
            leaseManager = leaseManager,
            faireExecutors = MinimalFaireExecutors(),
            tracer = MockTracer(),
        )
    }

    /** Fake [ConnectionScope] that passes a stub connection -- the fake store doesn't use it. */
    private class FakeConnectionScope : ConnectionScope {
        override fun <T> execute(block: (java.sql.Connection) -> T): T = block(UNUSED_CONNECTION)
    }

    /**
     * Tracks created and released pools with 1-based lease indices matching
     * [com.faire.cluster.leasing.RealLeaseManager]. Leases start unowned;
     * call [acquireLease] to simulate a lease acquisition via the listener.
     */
    private class TrackingLeaseManager(
        private val onRelease: (LeasePool) -> Unit = {},
    ) : LeaseManager {
        val createdPools = CopyOnWriteArrayList<LeasePool>()
        val releasedPools = CopyOnWriteArrayList<LeasePool>()
        val resized = CountDownLatch(1)
        private val poolLeases = ConcurrentHashMap<String, List<Lease>>()
        private val resizeFailuresRemaining = AtomicInteger(0)

        /** Makes the next [count] resizePool calls throw, to simulate transient resize failures. */
        fun failNextResizes(count: Int) {
            resizeFailuresRemaining.set(count)
        }

        /** Simulate acquiring a 1-based lease index by calling the pool's listener. */
        fun acquireLease(domain: String, leaseIndex: Int) {
            val leases = poolLeases[domain] ?: error("No pool for domain $domain")
            val lease = leases.first { it.index == leaseIndex }
            lease.listener?.acquired(lease)
        }

        override fun createLeasePool(
            domain: String,
            size: Int,
            leaseListener: LeaseChangedListener?,
        ): LeasePool {
            // Mirror RealLeaseManager: 1-based indices (1..size).
            val leases = (1..size).map { index ->
                Lease(
                    leaseKey = "$domain:$index",
                    domain = domain,
                    index = index,
                    listener = leaseListener,
                )
            }
            val pool = LeasePool(leases, domain, size, leaseListener)
            createdPools.add(pool)
            poolLeases[domain] = leases
            return pool
        }

        override fun releasePool(pool: LeasePool) {
            releasedPools.add(pool)
            onRelease(pool)
        }

        override fun resizePool(oldPool: LeasePool, newSize: Int): LeasePool {
            if (resizeFailuresRemaining.get() > 0) {
                resizeFailuresRemaining.decrementAndGet()
                throw RuntimeException("simulated transient resize failure")
            }
            releasePool(oldPool)
            val pool = createLeasePool(oldPool.domain, newSize, oldPool.listener)
            resized.countDown()
            return pool
        }
    }
}
