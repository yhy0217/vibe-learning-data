package com.faire.core.event.e2e

import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.core.event.EventEmptyMapBindingsModule
import com.faire.core.event.EventPublisher
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.EventWrapper
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_BUFFER_DELAY_MILLIS
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_BUFFER_MINIMUM_BATCH_SIZE
import com.faire.core.event.e2e.TestE2EEvent.Companion.STREAM_NAME
import com.faire.core.event.e2e.publishing.E2EEventServiceEventPublisher
import com.faire.core.event.e2e.publishing.FakeE2EEventServiceEventPublisher
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.inject.ActionScoper
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.faire.test.asserts.containsExactly
import com.faire.vendor.datadog.FakeDatadogApiModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch

@TagProductArea(ProductArea.E2E)
@DisableInjectorCache
internal class RealE2EEventBusTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            Modules.override(E2EEventBusModule)
                .with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<E2EEventServiceEventPublisher>().to<FakeE2EEventServiceEventPublisher>()
                        }
                    },
                ),
            RealEventPublisherModule(),
            TestJobPublisherModule(),
            FakeDatadogApiModule,
            CommonGsonAdaptersModule,
            TestWriteModeAdjudicatorModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<Transactor>().toInstance(FakeTransactor)
                    bind<ServiceName>().toInstance(ServiceName("test"))

                    install(EventEmptyMapBindingsModule)

                    install(EventPublisherModule.create<TestE2EEvent>())
                }
            },
        )
        .build()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var eventPublisher: EventPublisher

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var e2EEventServiceEventPublisher: FakeE2EEventServiceEventPublisher

    @Inject
    private lateinit var e2EEventBus: E2EEventBus

    @Test(timeout = 500) // timeout after 500ms
    fun `publish multiple events sequentially`() {
        eventPublisher.publish(TestE2EEvent("test-event"))
        eventPublisher.publish(TestE2EEvent("test-event"))

        verifyEventsProcessed(publishedAt = clock.currentDateTime())
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `publish in batch`() {
        val publishedAt = clock.currentDateTime()
        eventPublisher.publishBatch(
            events = listOf(TestE2EEvent("test-event"), TestE2EEvent("test-event")),
            publishedAt = publishedAt,
        )

        verifyEventsProcessed(publishedAt)
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `publish in batch with published at earlier than now`() {
        // publish in the past, ensure it gets propagated correctly.
        val publishedAt = clock.currentDateTime().minusDays(1)

        eventPublisher.publishBatch(
            events = listOf(TestE2EEvent("test-event"), TestE2EEvent("test-event")),
            publishedAt = publishedAt,
        )

        verifyEventsProcessed(publishedAt)
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `publish with delay to ensure batching`() {
        // We use 50 to ensure there's enough time for code to run in parallel for the batch. Try to avoid flakiness.
        val eventBufferDelay = Duration.ofMillis(50)
        setEventPublishDelay(eventBufferDelay)

        // Set a batch size of 5 to ensure we will wait for the timer to delay.
        setMinimumBatchSize(5)

        val publishedAt = clock.currentDateTime()

        actionScoper.with(initialSeedData = mapOf()) {
            // Publish three events over two publishes.
            eventPublisher.publish(TestE2EEvent("test-event"))
            eventPublisher.publishBatch(
                events = listOf(TestE2EEvent("test-event-2"), TestE2EEvent("test-event-2")),
                publishedAt = publishedAt,
            )
        }

        // Advance the clock to cause the `Buffer<>` to advance.
        // This previously used eventBufferDelay.plusMillis(10), but the .advance() method used seconds as the unit and so
        // it was just rounded down to zero.
        clock.advance(Duration.ZERO)

        e2EEventBus.publishBufferedEventsForStreams()

        // Await the latch to ensure we get published events
        e2EEventServiceEventPublisher.publishedEventsLatch.await()

        // Verify that all events are published in a single batch
        assertThat(e2EEventServiceEventPublisher.publishedBatches).hasSize(1)
        val publishedBatches = e2EEventServiceEventPublisher.publishedBatches.getValue(STREAM_NAME)

        assertThat(publishedBatches).singleElement()
            .asList()
            .containsExactly(
                wrapper(TestE2EEvent("test-event"), publishedAt),
                wrapper(TestE2EEvent("test-event-2"), publishedAt),
                wrapper(TestE2EEvent("test-event-2"), publishedAt),
            )
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `publishBufferedEventsForStreams immediately publishes any enqueued events`() {
        // We use 500 to ensure there's enough time for code to run in parallel for the batch. Try to avoid flakiness.
        setEventPublishDelay(Duration.ofMillis(500))

        val publishedAt = clock.currentDateTime()

        actionScoper.with(initialSeedData = mapOf()) {
            // Publish three events over two publishes.
            eventPublisher.publish(TestE2EEvent("test-event"))
            eventPublisher.publishBatch(
                events = listOf(TestE2EEvent("test-event-2"), TestE2EEvent("test-event-2")),
                publishedAt = publishedAt,
            )

            e2EEventBus.publishBufferedEventsForStreams()
        }

        // Await the latch to ensure we get published events
        e2EEventServiceEventPublisher.publishedEventsLatch.await()

        // Verify that all events are published in a single batch
        assertThat(e2EEventServiceEventPublisher.publishedBatches).hasSize(1)
        val publishedBatches = e2EEventServiceEventPublisher.publishedBatches.getValue(STREAM_NAME)

        assertThat(publishedBatches).singleElement()
            .asList()
            .containsExactly(
                wrapper(TestE2EEvent("test-event"), publishedAt),
                wrapper(TestE2EEvent("test-event-2"), publishedAt),
                wrapper(TestE2EEvent("test-event-2"), publishedAt),
            )
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `ensure publishing is batching correctly`() {
        // Use zero delay to ensure events are immediately published in a batch.
        setEventPublishDelay(Duration.ofMillis(0))

        val publishedAt = clock.currentDateTime()

        // We will publish two batches, so await for two
        e2EEventServiceEventPublisher.publishedEventsLatch = CountDownLatch(2)

        actionScoper.with(initialSeedData = mapOf()) {
            eventPublisher.publish(TestE2EEvent("test-event"))

            // We need to sleep here to ensure that the zero delay doesn't pick up the next batch by accident.
            @Suppress("ThreadSleepShouldBeReplacedWithClock")
            Thread.sleep(100)

            eventPublisher.publishBatch(listOf(TestE2EEvent("test-event-2"), TestE2EEvent("test-event-2")), publishedAt)
        }

        // Await the latch to ensure we get published events
        e2EEventServiceEventPublisher.publishedEventsLatch.await()

        // Verify that all events are published in a single batch
        assertThat(e2EEventServiceEventPublisher.publishedBatches).hasSize(1)

        val eventBatches = e2EEventServiceEventPublisher.publishedBatches.getValue(STREAM_NAME)
        assertThat(eventBatches).hasSize(2)
        assertThat(eventBatches[0]).containsExactly(
            wrapper(TestE2EEvent("test-event"), publishedAt),
        )
        assertThat(eventBatches[1]).containsExactly(
            wrapper(TestE2EEvent("test-event-2"), publishedAt),
            wrapper(TestE2EEvent("test-event-2"), publishedAt),
        )
    }

    private fun verifyEventsProcessed(publishedAt: DateTime) {
        assertThat(e2EEventServiceEventPublisher.publishedEvents).containsExactly(
            STREAM_NAME to listOf(
                wrapper(TestE2EEvent("test-event"), publishedAt),
                wrapper(TestE2EEvent("test-event"), publishedAt),
            ),
        )
    }

    private fun wrapper(
        testE2EEvent: TestE2EEvent,
        publishedAt: DateTime,
    ): EventWrapper<TestE2EEvent> = EventWrapper(
        event = testE2EEvent,
        published_at = publishedAt,
        dispatched_at = clock.currentDateTime(),
        root_operation_id = null,
        root_operation_type = null,
        publisher = "test",
        publisher_region = "us-east-1",
        publisher_environment = Env.TEST,
    )

    private fun setEventPublishDelay(duration: Duration) {
        configVars.overrideConfigValue(E2E_EVENT_BUS_BUFFER_DELAY_MILLIS, duration.toMillis().toString())

        if (duration.isZero) {
            setMinimumBatchSize(0)
        }
    }

    private fun setMinimumBatchSize(batchSize: Int) {
        configVars.overrideConfigValue(E2E_EVENT_BUS_BUFFER_MINIMUM_BATCH_SIZE, batchSize.toString())
    }
}
