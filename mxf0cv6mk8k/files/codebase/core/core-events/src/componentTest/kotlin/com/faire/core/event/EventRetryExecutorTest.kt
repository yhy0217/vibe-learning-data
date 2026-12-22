package com.faire.core.event

import com.faire.core.event.TestEventConsumer.Companion.TEST_EVENT_STREAM
import com.faire.core.event.metrics.EventConsumerLabelScope
import com.faire.core.event.metrics.EventRetryDurationMetric
import com.faire.core.event.metrics.EventRetryHitsMetric
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.Clock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class EventRetryExecutorTest {

    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            EventEmptyMapBindingsModule,
            SingleEventConsumerModule.create<AllRegionsEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
            ),
            object : KAbstractModule() {
                override fun configure() {
                    bind<EventRetryExecutor>().to<RealEventRetryExecutor>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var eventRetryExecutor: EventRetryExecutor

    @Inject
    private lateinit var consumer: AllRegionsEventConsumer

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `resolveConsumers returns empty list when no consumers found`() {
        val consumers = eventRetryExecutor.resolveConsumers(
            streamName = StreamName("non-existent-stream"),
            consumerName = null,
        )

        assertThat(consumers).isEmpty()
    }

    @Test
    fun `resolveConsumers returns all consumers when no consumer name specified`() {
        val consumers = eventRetryExecutor.resolveConsumers(
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = null,
        )

        assertThat(consumers).hasSize(1)
        assertThat(consumers.single().area).isEqualTo(ProductArea.TEST)
        assertThat(consumers.single().resource).isEqualTo("com.faire.core.event.AllRegionsEventConsumer")
    }

    @Test
    fun `resolveConsumers resolves consumer by class name`() {
        val consumers = eventRetryExecutor.resolveConsumers(
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = AllRegionsEventConsumer::class.java.name,
        )

        assertThat(consumers.single().resource).isEqualTo(AllRegionsEventConsumer::class.java.name)
    }

    @Test
    fun `resolveConsumers resolves consumer persisted under a previous package`() {
        val consumers = eventRetryExecutor.resolveConsumers(
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = "com.faire.legacy.AllRegionsEventConsumer",
        )

        assertThat(consumers.single().resource).isEqualTo(AllRegionsEventConsumer::class.java.name)
    }

    @Test
    fun `resolveConsumers falls back to all stream consumers when consumer name matches nothing`() {
        val consumers = eventRetryExecutor.resolveConsumers(
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = "non-existent-consumer",
        )

        assertThat(consumers.single().resource).isEqualTo(AllRegionsEventConsumer::class.java.name)

        val errorMsg = TestErrorAppender.removeLastMessageContaining(
            "Couldn't find the consumer with name non-existent-consumer for stream test-event, " +
                "retrying all consumers for stream test-event",
        )
        assertThat(errorMsg).isNotNull()
    }

    @Test
    fun `executeConsumers successfully executes single consumer`() {
        consumer.consumedSingleEvents.clear()

        val event = TestEvent("test-event-id")
        val eventWrapper = EventWrapper(
            event = event,
            published_at = clock.currentDateTime(),
            dispatched_at = null,
            root_operation_id = "test-op-id",
            root_operation_type = "test-op-type",
            publisher = "test-publisher",
            publisher_region = null,
        )

        val consumers = eventRetryExecutor.resolveConsumers(
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = null,
        )

        val success = eventRetryExecutor.executeConsumers(
            consumers = consumers,
            eventWrapper = eventWrapper,
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = null,
        )

        assertThat(success).isTrue()
        assertThat(consumer.consumedSingleEvents).hasSize(1)
        assertThat(consumer.consumedSingleEvents.single()).isEqualTo(event)

        assertThatMetric(EventRetryDurationMetric)
            .withLabels(
                EventConsumerLabelScope.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                EventConsumerLabelScope.Labels.PUBLISHER withValue "test-publisher",
                EventConsumerLabelScope.Labels.EXTERNAL withValue false,
            )
            .recordedAtLeastOneMetric()

        assertThatMetric(EventRetryHitsMetric)
            .withLabels(
                EventRetryHitsMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                EventRetryHitsMetric.Labels.PUBLISHER withValue "test-publisher",
                EventRetryHitsMetric.Labels.EXTERNAL withValue false,
                EventRetryHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Success,
            )
            .hasCountOf(1)
    }

    @Test
    fun `executeConsumers returns false when consumer throws exception`() {
        consumer.consumedSingleEvents.clear()
        consumer.failNext = true

        val event = TestEvent("failing-event-id")
        val eventWrapper = EventWrapper(
            event = event,
            published_at = clock.currentDateTime(),
            dispatched_at = null,
            root_operation_id = null,
            root_operation_type = null,
            publisher = null,
            publisher_region = null,
        )

        val consumers = eventRetryExecutor.resolveConsumers(
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = null,
        )

        val success = eventRetryExecutor.executeConsumers(
            consumers = consumers,
            eventWrapper = eventWrapper,
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = null,
        )

        assertThat(success).isFalse()
        assertThat(consumer.consumedSingleEvents).isEmpty()

        assertThatMetric(EventRetryDurationMetric)
            .withLabels(
                EventConsumerLabelScope.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                EventConsumerLabelScope.Labels.EXTERNAL withValue false,
            )
            .recordedAtLeastOneMetric()

        assertThatMetric(EventRetryHitsMetric)
            .withLabels(
                EventRetryHitsMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                EventRetryHitsMetric.Labels.EXTERNAL withValue false,
                EventRetryHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Failed,
            )
            .hasCountOf(1)

        TestErrorAppender.removeLastMessageContaining("Consumer failed to consume retried event")
    }

    @Test
    fun `executeConsumers stops execution after first consumer failure`() {
        val event = TestEvent("stop-on-failure-test")
        val eventWrapper = EventWrapper(
            event = event,
            published_at = clock.currentDateTime(),
            dispatched_at = null,
            root_operation_id = null,
            root_operation_type = null,
            publisher = null,
            publisher_region = null,
        )

        // Track which consumers were called
        var firstConsumerCalled = false
        var secondConsumerCalled = false

        // Create manual consumer adapters to control order - first one fails, second should not execute
        val failingConsumer = EventRetryExecutor.ConsumerAdapter(
            resource = "FailingTestConsumer",
            area = ProductArea.TEST,
            consume = {
                firstConsumerCalled = true
                throw RuntimeException("simulating first consumer failure")
            },
        )
        val successConsumer = EventRetryExecutor.ConsumerAdapter(
            resource = "SuccessTestConsumer",
            area = ProductArea.TEST,
            consume = {
                secondConsumerCalled = true
            },
        )

        val success = eventRetryExecutor.executeConsumers(
            consumers = listOf(failingConsumer, successConsumer),
            eventWrapper = eventWrapper,
            streamName = StreamName(TEST_EVENT_STREAM),
            consumerName = null,
        )

        assertThat(success).isFalse()

        // First consumer should have been called and failed
        assertThat(firstConsumerCalled).isTrue()

        // Second consumer should never have been called since first one failed
        assertThat(secondConsumerCalled).isFalse()

        assertThatMetric(EventRetryDurationMetric)
            .withLabels(
                EventConsumerLabelScope.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                EventConsumerLabelScope.Labels.EXTERNAL withValue false,
            )
            .recordedAtLeastOneMetric()

        assertThatMetric(EventRetryHitsMetric)
            .withLabels(
                EventRetryHitsMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                EventRetryHitsMetric.Labels.EXTERNAL withValue false,
                EventRetryHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Failed,
            )
            .hasCountOf(1)

        val errorMsg = TestErrorAppender.removeLastMessageContaining(
            "Consumer failed to consume retried event",
        )
        assertThat(errorMsg).isNotNull()
    }
}
