package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.event.EventSettings.MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS
import com.faire.core.event.StreamEventDispatcher.EventStreamSource
import com.faire.core.event.StreamEventDispatcher.StreamRecord
import com.faire.core.event.TestEventConsumer.Companion.TEST_EVENT_STREAM_NAME
import com.faire.core.event.metrics.EventConsumerBatchSizeMetric
import com.faire.core.event.metrics.EventConsumerLabelScope.Labels
import com.faire.core.event.metrics.EventConsumerProcessEventHitsMetric
import com.faire.core.event.metrics.OtherRegionEventSleepCountMetric
import com.faire.core.event.metrics.OtherRegionEventSleepDurationMetric
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.test.assertInvariantViolationRecorded
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.priority.Priority
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.gson.Gson
import com.google.inject.Provider
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer

@TagProductArea(ProductArea.EVENTS)
@DisableInjectorCache
internal class BatchEventStreamConsumerDirectorTest {

    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            StreamEventDispatcherModule(),
            EventEmptyMapBindingsModule,
            MultiRegionTestEventConsumersModule,
            CollapsingTestEventConsumerModule,
        )
        .build()

    @Inject
    private lateinit var factory: BatchEventStreamConsumerDirector.Factory

    @Inject
    private lateinit var dispatcherFactory: StreamEventDispatcher.Factory

    @Inject
    private lateinit var multiRegionEventConsumerHelperFactory: MultiRegionEventConsumerHelper.Factory

    @Inject
    private lateinit var eventConsumptionMetricsDirectorFactory: EventConsumptionMetricsDirector.Factory

    @Inject
    private lateinit var awsRegionProvider: Provider<AwsRegion>

    @Inject
    private lateinit var allRegionsEventConsumer: AllRegionsEventConsumer

    @Inject
    private lateinit var collapsingEventConsumer: CollapsingTestEventConsumer

    @Inject
    private lateinit var eventConsumerConfigs: EventConsumerConfigs

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var gson: Gson

    private val retriedWrappers = mutableListOf<EventWrapper<*>>()
    private val retriedConsumerNames = mutableListOf<String>()

    private val recordingRetryHandler = object : EventRetryStrategy {
        override fun retryForDeserializationFailure(
            eventWrapperBase64: String,
            headers: Map<String, ByteArray>,
        ) = Unit

        override fun <E : Event> retryForConsumptionFailure(eventWrapper: EventWrapper<E>, consumerName: String) {
            retriedWrappers.add(eventWrapper)
            retriedConsumerNames.add(consumerName)
        }
    }

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS, 5_000L)
        RecordedMetrics.clear()
        allRegionsEventConsumer.clear()
        collapsingEventConsumer.clear()
        retriedWrappers.clear()
        retriedConsumerNames.clear()
    }

    @Test
    fun `all events passed are consumed, ensuring filtering happens in calling code`() {
        val consumers = setOf(allRegionsEventConsumer)
        val actor = createActor(consumers)

        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")

        actor.consumeBatch(
            consumer = allRegionsEventConsumer,
            wrappers = listOf(
                createWrapper(eventFromSameRegion, awsRegionProvider.get().region),
                createWrapper(eventFromAnotherRegion, "test-region"),
            ),
        )

        val events = listOf(eventFromSameRegion, eventFromAnotherRegion)
        assertThat(allRegionsEventConsumer.consumedSingleEvents).isEmpty()
        assertThat(allRegionsEventConsumer.consumedBatchEvents).containsExactly(events)
    }

    @Test
    fun `should not sleep if all events are filtered out when checking what to dispatch`() {
        val now = clock.currentDateTime()
        val consumers = setOf(allRegionsEventConsumer)

        val actor = createActor(consumers)

        actor.consumeBatch(
            consumer = allRegionsEventConsumer,
            wrappers = listOf(),
        )

        assertThat(clock.currentDateTime()).isEqualTo(now)
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `when consuming a batch of other region events, only sleep relative to the latest event`() {
        val now = clock.currentDateTime()
        val consumers = setOf(allRegionsEventConsumer)

        val actor = createActor(consumers)

        val event = TestEvent("event")

        actor.consumeBatch(
            consumer = allRegionsEventConsumer,
            wrappers = listOf(
                createWrapper(event, "other-region", now.minusSeconds(2)),
                createWrapper(event, "other-region", now.minusSeconds(1)),
                createWrapper(event, "other-region", now.minusSeconds(3)),
            ),
        )

        // latest event was 1s ago
        assertThat(clock.currentDateTime()).isEqualTo(now.plusSeconds(4))
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withLabels(
                OtherRegionEventSleepCountMetric.Labels.STREAM_NAME withValue "test-event",
            )
            .hasCountOf(1)
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withLabels(
                OtherRegionEventSleepDurationMetric.Labels.STREAM_NAME withValue "test-event",
            )
            .hasSumValueOf(4_000L)
    }

    @Test
    fun `when consuming a batch of other region events, don't sleep if all events are beyond the min time to consume`() {
        val now = clock.currentDateTime()
        val consumers = setOf(allRegionsEventConsumer)
        val actor = createActor(consumers)

        val event = TestEvent("event")

        actor.consumeBatch(
            consumer = allRegionsEventConsumer,
            wrappers = listOf(
                createWrapper(event, "other-region", now.minusSeconds(12)),
                createWrapper(event, "other-region", now.minusSeconds(11)),
                createWrapper(event, "other-region", now.minusSeconds(13)),
            ),
        )

        assertThat(clock.currentDateTime()).isEqualTo(now)
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `no sleep if no events are dispatched`() {
        val now = clock.currentDateTime()
        val consumers = setOf(allRegionsEventConsumer)
        // test both single event consumer and batch consumer
        val actor = createActor(consumers)

        actor.consumeBatch(allRegionsEventConsumer, listOf())

        assertThat(clock.currentDateTime()).isEqualTo(now)
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `when a collapsing consumer fails, only the collapsed wrappers are retried and warning includes both counts`() {
        val actor = createActor(setOf(collapsingEventConsumer), recordingRetryHandler)
        val firstWrapper = createWrapper(TestEvent("key-1"))
        val secondWrapper = createWrapper(TestEvent("key-1"))
        val thirdWrapper = createWrapper(TestEvent("key-2"))

        collapsingEventConsumer.collapseHandler = { events -> listOf(events[1], events[2]) }
        collapsingEventConsumer.failConsume = true

        val result = actor.consumeBatch(
            consumer = collapsingEventConsumer,
            wrappers = listOf(firstWrapper, secondWrapper, thirdWrapper),
        )

        assertThat(result).isFalse()
        assertThat(retriedWrappers).containsExactly(secondWrapper, thirdWrapper)
        assertThat(retriedConsumerNames).containsOnly(CollapsingTestEventConsumer::class.java.name)

        val warningEntry = TestWarningAppender.takeLastEntry()!!
        with(warningEntry) {
            assertThat(message).isEqualTo("Consumer failed to consume batch, will retry 2 of 3 events in job")
            assertThat(metadata).containsEntry(EventMetricLabels.TAG_RETRY_COUNT, 2)
            assertThat(metadata).containsEntry(EventMetricLabels.TAG_BATCH_SIZE, 3)
            assertThat(metadata).containsEntry(
                EventMetricLabels.TAG_EVENT_CONSUMER,
                CollapsingTestEventConsumer::class.java.name,
            )
        }

        val consumeSpan = tracer.finishedSpans().single { it.operationName() == EventMetricLabels.OPERATION_CONSUME }
        assertThat(consumeSpan.tags()[EventMetricLabels.TAG_BATCH_SIZE]).isEqualTo(3)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `when collapse throws, all wrappers are retried`() {
        val actor = createActor(setOf(collapsingEventConsumer), recordingRetryHandler)
        val firstWrapper = createWrapper(TestEvent("key-1"))
        val secondWrapper = createWrapper(TestEvent("key-1"))
        val thirdWrapper = createWrapper(TestEvent("key-2"))

        collapsingEventConsumer.failCollapse = true

        val result = actor.consumeBatch(
            consumer = collapsingEventConsumer,
            wrappers = listOf(firstWrapper, secondWrapper, thirdWrapper),
        )

        assertThat(result).isFalse()
        assertThat(collapsingEventConsumer.consumedBatchEvents).isEmpty()
        assertThat(retriedWrappers).containsExactly(firstWrapper, secondWrapper, thirdWrapper)

        val warningEntry = TestWarningAppender.takeLastEntry()!!
        with(warningEntry) {
            assertThat(message).isEqualTo("Consumer failed to consume batch, will retry 3 of 3 events in job")
            assertThat(metadata).containsEntry(EventMetricLabels.TAG_RETRY_COUNT, 3)
            assertThat(metadata).containsEntry(EventMetricLabels.TAG_BATCH_SIZE, 3)
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `when collapse returns an event that is not in the input, throws and retries all wrappers`() {
        val actor = createActor(setOf(collapsingEventConsumer), recordingRetryHandler)
        val firstWrapper = createWrapper(TestEvent("key-1"))
        val secondWrapper = createWrapper(TestEvent("key-2"))

        collapsingEventConsumer.collapseHandler = { events ->
            listOf(events.first(), TestEvent("not-in-input"))
        }

        val result = actor.consumeBatch(
            consumer = collapsingEventConsumer,
            wrappers = listOf(firstWrapper, secondWrapper),
        )

        assertThat(result).isFalse()
        assertThat(collapsingEventConsumer.consumedBatchEvents).isEmpty()
        assertInvariantViolationRecorded(
            key = "collapsing_batch_event_consumer.not_subset",
            reportingArea = ProductArea.EVENTS,
        )
        assertThat(retriedWrappers).containsExactly(firstWrapper, secondWrapper)

        val warningEntry = TestWarningAppender.takeLastEntry()!!
        with(warningEntry) {
            assertThat(message).isEqualTo("Consumer failed to consume batch, will retry 2 of 2 events in job")
            assertThat(metadata).containsEntry(EventMetricLabels.TAG_RETRY_COUNT, 2)
            assertThat(metadata).containsEntry(EventMetricLabels.TAG_BATCH_SIZE, 2)
        }
    }

    @Test
    fun `when batch has two distinct but equal events, identity mapping retries the right wrapper`() {
        val actor = createActor(setOf(collapsingEventConsumer), recordingRetryHandler)
        val firstEvent = TestEvent(shardingKey = "key", id = String("same".toCharArray()))
        val secondEvent = TestEvent(shardingKey = "key", id = String("same".toCharArray()))
        assertThat(firstEvent).isEqualTo(secondEvent).isNotSameAs(secondEvent)

        val firstWrapper = createWrapper(firstEvent, rootOperationId = "rop-first")
        val secondWrapper = createWrapper(secondEvent, rootOperationId = "rop-second")

        collapsingEventConsumer.collapseHandler = { events -> listOf(events[1]) }
        collapsingEventConsumer.failConsume = true

        val result = actor.consumeBatch(
            consumer = collapsingEventConsumer,
            wrappers = listOf(firstWrapper, secondWrapper),
        )

        assertThat(result).isFalse()
        assertThat(retriedWrappers).hasSize(1)
        assertThat(retriedWrappers.single()).isSameAs(secondWrapper)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `plain BatchEventConsumer retries all wrappers and logs full batch count`() {
        val actor = createActor(setOf(allRegionsEventConsumer), recordingRetryHandler)
        val firstWrapper = createWrapper(TestEvent("key-1"))
        val secondWrapper = createWrapper(TestEvent("key-1"))
        val thirdWrapper = createWrapper(TestEvent("key-2"))

        allRegionsEventConsumer.failNext = true

        val result = actor.consumeBatch(
            consumer = allRegionsEventConsumer,
            wrappers = listOf(firstWrapper, secondWrapper, thirdWrapper),
        )

        assertThat(result).isFalse()
        assertThat(retriedWrappers).containsExactly(firstWrapper, secondWrapper, thirdWrapper)

        val warningEntry = TestWarningAppender.takeLastEntry()!!
        with(warningEntry) {
            assertThat(message).isEqualTo("Consumer failed to consume batch, will retry 3 of 3 events in job")
            assertThat(metadata).containsEntry(EventMetricLabels.TAG_RETRY_COUNT, 3)
            assertThat(metadata).containsEntry(EventMetricLabels.TAG_BATCH_SIZE, 3)
        }
    }

    @Test
    fun `metrics still count raw events for collapsing consumer on success and failure`() {
        val consumerProviders = EventStreamConsumerProviders.of(
            streamName = TEST_EVENT_STREAM_NAME,
            eventConsumerConfigs = eventConsumerConfigs,
            singleEventConsumers = setOf(),
            batchEventConsumers = setOf(collapsingEventConsumer),
        )
        val dispatcher = dispatcherFactory.create(
            streamId = "test-stream",
            logId = "test-log",
            consumerProviders = consumerProviders,
            retryHandler = recordingRetryHandler,
        )

        val successRecords = listOf(
            createRecord(TestEvent("key-1"), publisher = "success-publisher"),
            createRecord(TestEvent("key-1"), publisher = "success-publisher"),
            createRecord(TestEvent("key-2"), publisher = "success-publisher"),
        )
        dispatcher.dispatchRecords(successRecords, EventStreamSource.KAFKA)

        assertThat(collapsingEventConsumer.consumedBatchEvents).containsExactly(
            listOf(TestEvent("key-1"), TestEvent("key-2")),
        )
        assertThat(retriedWrappers).isEmpty()

        collapsingEventConsumer.failConsume = true
        val failedRecords = listOf(
            createRecord(TestEvent("key-1"), publisher = "failed-publisher"),
            createRecord(TestEvent("key-1"), publisher = "failed-publisher"),
            createRecord(TestEvent("key-1"), publisher = "failed-publisher"),
        )
        dispatcher.dispatchRecords(failedRecords, EventStreamSource.KAFKA)

        assertThat(retriedWrappers).hasSize(1)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasCountOf(2)
            .hasSumValueOf(6)

        val hitsMetricAssert = assertThatMetric(EventConsumerProcessEventHitsMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.EXTERNAL withValue false,
                Labels.PUBLISHER_REGION withValue "",
                Labels.PRIORITY withValue Priority.CRITICAL,
            )

        hitsMetricAssert
            .withLabels(
                Labels.PUBLISHER withValue "success-publisher",
                EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Success,
            )
            .hasCountOf(3)

        hitsMetricAssert
            .withLabels(
                Labels.PUBLISHER withValue "failed-publisher",
                EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Failed,
            )
            .hasCountOf(3)
    }

    private fun createActor(
        batchEventConsumers: Set<BatchEventConsumer<TestEvent>>,
        retryHandler: EventRetryStrategy = recordingRetryHandler,
    ): BatchEventStreamConsumerDirector {
        val consumers = EventStreamConsumerProviders.of(TEST_EVENT_STREAM_NAME, eventConsumerConfigs, setOf(), batchEventConsumers)
        return factory.create(
            consumerProviders = consumers,
            multiRegionEventConsumerHelper = multiRegionEventConsumerHelperFactory.create(TEST_EVENT_STREAM_NAME),
            eventConsumptionMetricsDirector = eventConsumptionMetricsDirectorFactory.create(
                consumerProviders = consumers,
                streamId = "test-stream",
            ),
            retryHandler = retryHandler,
        )
    }

    private fun createWrapper(
        event: Event,
        publisherRegion: String? = null,
        dispatchedAt: DateTime? = clock.currentDateTime(),
        rootOperationId: String? = null,
    ): EventWrapper<Event> = EventWrapper(
        event = event,
        published_at = clock.currentDateTime(),
        dispatched_at = dispatchedAt,
        root_operation_id = rootOperationId,
        root_operation_type = null,
        publisher = null,
        publisher_region = publisherRegion,
    )

    private fun createRecord(
        event: Event,
        publisher: String,
    ): StreamRecord {
        val wrapper = EventWrapper(
            event = event,
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = publisher,
            publisher_region = null,
        )
        return StreamRecord(
            approximateArrivalTimestamp = clock.currentInstant(),
            data = ByteBuffer.wrap(gson.toJson(wrapper).toByteArray()),
        )
    }

    private fun BatchEventStreamConsumerDirector.consumeBatch(
        consumer: BatchEventConsumer<TestEvent>,
        wrappers: List<EventWrapper<Event>>,
    ): Boolean = consumeBatch(
        consumerProvider = consumer.getProvider<BatchEventConsumer<Event>>(),
        publisher = "test-region",
        publisherRegion = "test-publisher",
        wrappers = wrappers,
        logMetadata = mapOf(),
    )
}
