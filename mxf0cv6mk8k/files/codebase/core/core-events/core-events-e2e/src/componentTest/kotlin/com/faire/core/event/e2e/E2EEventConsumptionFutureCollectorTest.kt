package com.faire.core.event.e2e

import com.faire.core.env.ConfigVars
import com.faire.core.env.FakeEnvModule
import com.faire.core.event.StreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

private val STREAM_NAME_1 = StreamName("TEST_1")
private val STREAM_NAME_2 = StreamName("TEST_2")

@TagProductArea(ProductArea.E2E)
internal class E2EEventConsumptionFutureCollectorTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FakeEnvModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<E2EEventBus>().to<FakeE2EEventBus>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var eventConsumptionFutureCollector: E2EEventConsumptionFutureCollector

    @Inject
    private lateinit var e2EEventBus: FakeE2EEventBus

    private val stream1Marker = StreamMarker()
    private val stream2Marker = StreamMarker()

    private val waitForTestStartLatch = CountDownLatch(1)

    /**
     * Number of threads roughly needed such that we never have the executor starved, but it doesn't grab _too_ many
     * threads.
     */
    private val threadsForTest = 8

    private val executor = Executors.newFixedThreadPool(threadsForTest)

    /**
     * Create a future that will wait for [waitForTestStartLatch] to count down before starting. This allows for ensuring
     * tests run in expected ways.
     *
     * Note: Registers futures into [executor].
     */
    private fun latchedFuture(block: () -> Unit): CompletableFuture<Unit> {
        return CompletableFuture.supplyAsync(
            {
                waitForTestStartLatch.await()
                block()
            },
            executor,
        )
    }

    @Before
    fun setUp() {
        configVars.overrideConfigValue(E2EEventBusConfigKey.E2E_EVENT_BUS_SERVICE_URLS, "https://backend,https://catalogs")
    }

    @After
    fun cleanup() {
        executor.shutdown()
    }

    @Test(timeout = 500)
    fun `successfully joins multiple stream names`() {
        eventConsumptionFutureCollector.addEventPublishFutures(
            streamName = STREAM_NAME_1,
            futures = listOf(
                latchedFuture { stream1Marker.mark(10) },
                latchedFuture { stream1Marker.mark(11) },
            ),
        )

        eventConsumptionFutureCollector.addEventPublishFutures(
            streamName = STREAM_NAME_2,
            futures = listOf(
                latchedFuture { stream2Marker.mark(20) },
                latchedFuture { stream2Marker.mark(21) },
            ),
        )

        eventConsumptionFutureCollector.addEventPublishFutures(
            streamName = STREAM_NAME_1,
            futures = listOf(
                latchedFuture { stream1Marker.mark(12) },
            ),
        )

        waitForTestStartLatch.countDown()

        // 500 millis should be _more_ than enough to join all the futures
        eventConsumptionFutureCollector.joinAll(Duration.ofMillis(500))

        assertThat(stream1Marker.marked).containsExactlyInAnyOrder(10, 11, 12)
        assertThat(stream2Marker.marked).containsExactlyInAnyOrder(20, 21)
        assertThat(e2EEventBus.publishAllEventsCounter.get()).isGreaterThanOrEqualTo(1)
    }

    @Test(timeout = 500)
    fun `if stream future times out, warn message is logged`() {
        // Use a latch to always lock till we finish the test chunk
        val timeoutLatch = CountDownLatch(1)

        eventConsumptionFutureCollector.addEventPublishFutures(
            streamName = STREAM_NAME_1,
            futures = listOf(
                latchedFuture { stream1Marker.mark(10) },
                latchedFuture { stream1Marker.mark(11) },
                latchedFuture {
                    timeoutLatch.await()
                },
            ),
        )

        waitForTestStartLatch.countDown()

        eventConsumptionFutureCollector.joinAll(Duration.ofMillis(10))

        // unblock the future that is "timing out"
        timeoutLatch.countDown()

        assertThat(stream1Marker.marked).containsExactlyInAnyOrder(10, 11)
        assertThat(e2EEventBus.publishAllEventsCounter.get()).isGreaterThanOrEqualTo(1)
    }

    private class StreamMarker {
        private val _marked = mutableListOf<Int>()

        @get:Synchronized
        val marked
            get() = _marked.toList()

        @Synchronized
        fun mark(value: Int) {
            _marked += value
        }
    }
}
