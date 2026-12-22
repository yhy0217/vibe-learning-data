package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.event.StreamEventDispatcher.EventStreamSource
import com.faire.core.event.StreamEventDispatcher.StreamRecord
import com.faire.core.event.TestEventConsumer.Companion.TEST_EVENT_STREAM_NAME
import com.faire.core.event.metrics.BackfillSplitBackfillEventsMetric
import com.faire.core.event.metrics.BackfillSplitBackfillEventsMetric.Outcome
import com.faire.core.event.metrics.BackfillSplitCallsPerChunkMetric
import com.faire.core.event.metrics.BackfillSplitCapFallbackMetric
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClock
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.TypeLiteral
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProviderModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Optional

private const val FOO_BACKFILL_RUN = "FooBackfill::1"
private const val LIVE_ROOT_OPERATION_ID = "live-rop"

@TagProductArea(ProductArea.EVENTS)
@DisableInjectorCache
internal class RealStreamEventDispatcherRootOperationTest {

    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestJobPublisherModule(),
            DefaultSettingsModule(),
            StreamEventDispatcherModule(),
            EventEmptyMapBindingsModule,
            MultiRegionTestEventConsumersModule,
            BatchEventConsumerModule.create<DoNotSplitTestEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
            ),
            object : KAbstractModule() {
                override fun configure() {
                    bind<Transactor>().toInstance(FakeTransactor)
                    bind<EventRetryExecutor>().to<RealEventRetryExecutor>()

                    install(
                        AmazonSqsQueueConfig.builder<EventRetryJob>()
                            .queueName("kinesis-event-retry")
                            .jobPriority(JobPriority.NORMAL)
                            .handlerClass<KinesisEventRetryJobHandler>()
                            .maxAttempts(10)
                            .buildModule(),
                    )
                }
            },
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindSeedData(object : TypeLiteral<Optional<RequestInformation>>() {})
                }
            },
        )
        .build()

    @Inject
    private lateinit var factory: StreamEventDispatcher.Factory

    @Inject
    private lateinit var eventConsumerConfigs: EventConsumerConfigs

    @Inject
    private lateinit var allRegionsEventConsumer: AllRegionsEventConsumer

    @Inject
    private lateinit var otherRegionsEventConsumer: OtherRegionsEventConsumer

    @Inject
    private lateinit var doNotSplitEventConsumer: DoNotSplitTestEventConsumer

    @Inject
    private lateinit var awsRegionProvider: Provider<AwsRegion>

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var tracer: MockTracer

    @Test
    fun `event process span keeps ROP when the whole batch shares one root operation`() {
        val events = listOf(TestEvent(1, "1"), TestEvent(2, "2")).map {
            wrapperWithRop(it, rootOperationId = "rop-shared", rootOperationType = "SharedType")
        }

        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = events.map { record(it) },
            source = EventStreamSource.KAFKA,
        )

        val processSpan = tracer.finishedSpans().single { it.operationName() == "event.process" }
        assertThat(processSpan.tags()[LoggingMdc.ROOT_OPERATION_ID_KEY]).isEqualTo("rop-shared")
        assertThat(processSpan.tags()[LoggingMdc.ROOT_OPERATION_TYPE_KEY]).isEqualTo("SharedType")
    }

    @Test
    fun `event process span drops ROP and ROPT when rops differ even if the type is shared`() {
        val events = listOf(
            wrapperWithRop(TestEvent(1, "1"), rootOperationId = "rop-a", rootOperationType = "SharedType"),
            wrapperWithRop(TestEvent(2, "2"), rootOperationId = "rop-b", rootOperationType = "SharedType"),
        )

        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = events.map { record(it) },
            source = EventStreamSource.KAFKA,
        )

        val processSpan = tracer.finishedSpans().single { it.operationName() == "event.process" }
        assertThat(processSpan.tags()[LoggingMdc.ROOT_OPERATION_ID_KEY]).isNotIn("rop-a", "rop-b")
        assertThat(processSpan.tags()[LoggingMdc.ROOT_OPERATION_TYPE_KEY]).isEqualTo("event.process")
    }

    @Test
    fun `splits backfill events into their own chunk when the stream is enabled with a wildcard`() {
        settingsMutator.writeSingleValue(EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK, setOf("*"))

        val (backfillEvent, liveEvent) = dispatchBackfillAndLiveEvents()

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactlyInAnyOrder(listOf(backfillEvent), listOf(liveEvent))
    }

    @Test
    fun `splits backfill events when the stream is named explicitly in the setting`() {
        settingsMutator.writeSingleValue(
            EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK,
            setOf(TEST_EVENT_STREAM_NAME.streamName),
        )

        val (backfillEvent, liveEvent) = dispatchBackfillAndLiveEvents()

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactlyInAnyOrder(listOf(backfillEvent), listOf(liveEvent))
    }

    @Test
    fun `does not split backfill events when a different stream is named in the setting`() {
        settingsMutator.writeSingleValue(
            EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK,
            setOf("some-other-stream"),
        )

        val (backfillEvent, liveEvent) = dispatchBackfillAndLiveEvents()

        assertThat(allRegionsEventConsumer.consumedBatchEvents).hasSize(1)
        assertThat(allRegionsEventConsumer.consumedBatchEvents.single())
            .containsExactlyInAnyOrder(backfillEvent, liveEvent)
    }

    @Test
    fun `does not split backfill events when the setting is empty`() {
        val (backfillEvent, liveEvent) = dispatchBackfillAndLiveEvents()

        assertThat(allRegionsEventConsumer.consumedBatchEvents).hasSize(1)
        assertThat(allRegionsEventConsumer.consumedBatchEvents.single())
            .containsExactlyInAnyOrder(backfillEvent, liveEvent)
    }

    @Test
    fun `keeps distinct backfills in separate chunks but groups same-backfill events together`() {
        settingsMutator.writeSingleValue(EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK, setOf("*"))

        val backfillA1 = TestEvent(1, "a1")
        val backfillA2 = TestEvent(2, "a2")
        val backfillB = TestEvent(3, "b")
        val liveEvent = TestEvent(4, "live")
        val events = listOf(
            backfillWrapper(backfillA1, rootOperationId = "com.faire.core.event.FooBackfill::1"),
            backfillWrapper(backfillA2, rootOperationId = "com.faire.core.event.FooBackfill::1"),
            backfillWrapper(backfillB, rootOperationId = "com.faire.core.event.BarBackfill::2"),
            wrapperWithRop(liveEvent, rootOperationId = LIVE_ROOT_OPERATION_ID),
        )

        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = events.map { record(it) },
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactlyInAnyOrder(listOf(backfillA1, backfillA2), listOf(backfillB), listOf(liveEvent))
    }

    @Test
    fun `does not split by root operation id alone when the root operation type is not Backfill`() {
        settingsMutator.writeSingleValue(EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK, setOf("*"))
        val taskEvent = TestEvent(1, "task")
        val liveEvent = TestEvent(2, "live")

        dispatch(
            wrapperWithRop(taskEvent, rootOperationId = "BackfillFooTask::1", rootOperationType = "task"),
            wrapperWithRop(liveEvent, rootOperationId = LIVE_ROOT_OPERATION_ID),
        )

        assertThat(allRegionsEventConsumer.consumedBatchEvents).containsExactly(listOf(taskEvent, liveEvent))
    }

    @Test
    fun `keeps a backfill event in the live chunk when live traffic has the same sharding key`() {
        settingsMutator.writeSingleValue(EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK, setOf("*"))

        val chunk = dispatchSharedKeyChunk()

        assertThat(allRegionsEventConsumer.consumedBatchEvents).containsExactly(
            listOf(chunk.liveOther, chunk.backfillShared, chunk.liveShared),
            listOf(chunk.backfillOwn),
        )
    }

    @Test
    fun `single event consumers see the unsplit chunk in dispatch order`() {
        settingsMutator.writeSingleValue(EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK, setOf("*"))
        val backfillEvent = TestEvent(1, "backfill")
        val liveEvent = TestEvent(2, "live")

        dispatch(
            backfillWrapper(
                backfillEvent,
                rootOperationId = FOO_BACKFILL_RUN,
                dispatchedAt = clock.currentDateTime().plusSeconds(1),
            ),
            wrapperWithRop(liveEvent, rootOperationId = LIVE_ROOT_OPERATION_ID),
        )

        assertThat(allRegionsEventConsumer.consumedSingleEvents).containsExactly(liveEvent, backfillEvent)
        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactly(listOf(backfillEvent), listOf(liveEvent))
    }

    @Test
    fun `splits backfill events when ENABLE_BACKFILL_CHUNK_SPLIT is true without legacy allowlist`() {
        settingsMutator.writeSingleValue(EventSettings.ENABLE_BACKFILL_CHUNK_SPLIT, true)

        val (backfillEvent, liveEvent) = dispatchBackfillAndLiveEvents()

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactlyInAnyOrder(listOf(backfillEvent), listOf(liveEvent))
    }

    @Test
    fun `does not split backfill events when stream is in BACKFILL_CHUNK_SPLIT_EXCLUDED_STREAMS`() {
        settingsMutator.writeSingleValue(EventSettings.ENABLE_BACKFILL_CHUNK_SPLIT, true)
        settingsMutator.writeSingleValue(EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK, setOf("*"))
        settingsMutator.writeSingleValue(
            EventSettings.BACKFILL_CHUNK_SPLIT_EXCLUDED_STREAMS,
            setOf(TEST_EVENT_STREAM_NAME.streamName),
        )

        val (backfillEvent, liveEvent) = dispatchBackfillAndLiveEvents()

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactly(listOf(backfillEvent, liveEvent))

        allRegionsEventConsumer.clear()
        settingsMutator.writeSingleValue(EventSettings.BACKFILL_CHUNK_SPLIT_EXCLUDED_STREAMS, setOf("*"))

        val (backfillEvent2, liveEvent2) = dispatchBackfillAndLiveEvents()

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactly(listOf(backfillEvent2, liveEvent2))
    }

    @Test
    fun `isolates DO_NOT_SPLIT batch consumers from sibling SPLIT consumers on the same stream`() {
        settingsMutator.writeSingleValue(EventSettings.ENABLE_BACKFILL_CHUNK_SPLIT, true)
        val backfillEvent = TestEvent(1, "backfill")
        val liveEvent = TestEvent(2, "live")

        createDispatcher(setOf(), setOf(allRegionsEventConsumer, doNotSplitEventConsumer)).dispatchRecords(
            records = listOf(
                backfillWrapper(backfillEvent, rootOperationId = FOO_BACKFILL_RUN),
                wrapperWithRop(liveEvent, rootOperationId = LIVE_ROOT_OPERATION_ID),
            ).map { record(it) },
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactlyInAnyOrder(listOf(backfillEvent), listOf(liveEvent))
        assertThat(doNotSplitEventConsumer.consumedBatchEvents)
            .containsExactly(listOf(backfillEvent, liveEvent))
    }

    @Test
    fun `falls back to unsplit chunk and increments cap_fallback metric when calls exceed BACKFILL_SPLIT_MAX_CALLS_PER_CHUNK`() {
        settingsMutator.writeSingleValue(EventSettings.ENABLE_BACKFILL_CHUNK_SPLIT, true)
        settingsMutator.writeSingleValue(EventSettings.BACKFILL_SPLIT_MAX_CALLS_PER_CHUNK, 2)

        val backfillA = TestEvent(1, "a")
        val backfillB = TestEvent(2, "b")
        val liveEvent = TestEvent(3, "live")
        val records = listOf(
            backfillWrapper(backfillA, rootOperationId = "com.faire.core.event.FooBackfill::1"),
            backfillWrapper(backfillB, rootOperationId = "com.faire.core.event.BarBackfill::2"),
            wrapperWithRop(liveEvent, rootOperationId = LIVE_ROOT_OPERATION_ID),
        ).map { record(it) }

        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = records,
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactly(listOf(backfillA, backfillB, liveEvent))
        MetricAssert.assertThatMetric(BackfillSplitCapFallbackMetric)
            .withLabels(BackfillSplitCapFallbackMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM_NAME.streamName)
            .hasCountOf(1)

        allRegionsEventConsumer.clear()
        settingsMutator.writeSingleValue(EventSettings.BACKFILL_SPLIT_MAX_CALLS_PER_CHUNK, 3)

        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = records,
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactlyInAnyOrder(listOf(backfillA), listOf(backfillB), listOf(liveEvent))
        MetricAssert.assertThatMetric(BackfillSplitCapFallbackMetric)
            .withLabels(BackfillSplitCapFallbackMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM_NAME.streamName)
            .hasCountOf(1)
    }

    @Test
    fun `does not apply cap to legacy allowlist when ENABLE_BACKFILL_CHUNK_SPLIT is false`() {
        settingsMutator.writeSingleValue(
            EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK,
            setOf(TEST_EVENT_STREAM_NAME.streamName),
        )
        val backfillEvents = (1..6).map { TestEvent(it, "backfill-$it") }
        val records = backfillEvents.mapIndexed { index, event ->
            record(backfillWrapper(event, rootOperationId = "com.faire.core.event.Backfill$index::$index"))
        }

        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = records,
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactlyInAnyOrderElementsOf(backfillEvents.map { listOf(it) })
        MetricAssert.assertThatMetric(BackfillSplitCapFallbackMetric).withAnyLabels().recordedNoMetrics()

        allRegionsEventConsumer.clear()
        settingsMutator.writeSingleValue(EventSettings.ENABLE_BACKFILL_CHUNK_SPLIT, true)

        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = records,
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumedBatchEvents).containsExactly(backfillEvents)
        MetricAssert.assertThatMetric(BackfillSplitCapFallbackMetric)
            .withLabels(BackfillSplitCapFallbackMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM_NAME.streamName)
            .hasCountOf(1)
    }

    @Test
    fun `records grouped split shadow metrics without changing dispatch`() {
        val chunk = dispatchSharedKeyChunk()

        assertThat(allRegionsEventConsumer.consumedBatchEvents).containsExactly(
            listOf(chunk.liveOther, chunk.backfillShared, chunk.backfillOwn, chunk.liveShared),
        )
        assertThatBackfillEvents(Outcome.OWN_CALL).hasCountOf(1)
        assertThatBackfillEvents(Outcome.SHARED_CALL).hasCountOf(1)
        assertThatCallsPerChunk().hasCountOf(1L).hasSumValueOf(2)
    }

    @Test
    fun `records no split shadow metrics for live-only chunks or when the kill switch is off`() {
        dispatch(wrapperWithRop(TestEvent(1, "live"), rootOperationId = LIVE_ROOT_OPERATION_ID))
        settingsMutator.writeSingleValue(EventSettings.BACKFILL_SPLIT_SHADOW_METRICS_ENABLED, false)
        dispatch(backfillWrapper(TestEvent(2, "backfill"), rootOperationId = FOO_BACKFILL_RUN))

        assertThat(allRegionsEventConsumer.consumedBatchEvents).hasSize(2)
        MetricAssert.assertThatMetric(BackfillSplitBackfillEventsMetric).withAnyLabels().recordedNoMetrics()
        MetricAssert.assertThatMetric(BackfillSplitCallsPerChunkMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `records no split shadow metrics when every batch consumer filters the events out`() {
        val sameRegionBackfill = wrapperWithRop(
            TestEvent(1, "backfill"),
            rootOperationId = FOO_BACKFILL_RUN,
            rootOperationType = LoggingMdc.OPT_BACKFILL,
            publisherRegion = awsRegionProvider.get().region,
        )

        createDispatcher(setOf(), setOf(otherRegionsEventConsumer)).dispatchRecords(
            records = listOf(record(sameRegionBackfill)),
            source = EventStreamSource.KAFKA,
        )

        MetricAssert.assertThatMetric(BackfillSplitBackfillEventsMetric).withAnyLabels().recordedNoMetrics()
        MetricAssert.assertThatMetric(BackfillSplitCallsPerChunkMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun assertThatBackfillEvents(
        outcome: Outcome,
    ): MetricAssert.CounterAssert<BackfillSplitBackfillEventsMetric, Long> {
        return MetricAssert.assertThatMetric(BackfillSplitBackfillEventsMetric).withLabels(
            BackfillSplitBackfillEventsMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM_NAME.streamName,
            BackfillSplitBackfillEventsMetric.Labels.STRATEGY withValue BackfillSplitStrategy.GROUPED,
            BackfillSplitBackfillEventsMetric.Labels.OUTCOME withValue outcome,
        )
    }

    private fun assertThatCallsPerChunk(): MetricAssert.DistributionAssert<BackfillSplitCallsPerChunkMetric, Long> {
        return MetricAssert.assertThatMetric(BackfillSplitCallsPerChunkMetric).withLabels(
            BackfillSplitCallsPerChunkMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM_NAME.streamName,
            BackfillSplitCallsPerChunkMetric.Labels.STRATEGY withValue BackfillSplitStrategy.GROUPED,
        )
    }

    private data class SharedKeyChunk(
        val liveOther: TestEvent,
        val backfillShared: TestEvent,
        val backfillOwn: TestEvent,
        val liveShared: TestEvent,
    )

    private fun dispatchSharedKeyChunk(): SharedKeyChunk {
        val chunk = SharedKeyChunk(
            liveOther = TestEvent(1, "live-other"),
            backfillShared = TestEvent(2, "backfill-shared"),
            backfillOwn = TestEvent(3, "backfill-own"),
            liveShared = TestEvent(2, "live-shared"),
        )
        dispatch(
            wrapperWithRop(chunk.liveOther, rootOperationId = LIVE_ROOT_OPERATION_ID),
            backfillWrapper(chunk.backfillShared, rootOperationId = FOO_BACKFILL_RUN),
            backfillWrapper(chunk.backfillOwn, rootOperationId = FOO_BACKFILL_RUN),
            wrapperWithRop(chunk.liveShared, rootOperationId = LIVE_ROOT_OPERATION_ID),
        )
        return chunk
    }

    private fun dispatch(vararg wrappers: EventWrapper<Event>) {
        createDispatcher(setOf(allRegionsEventConsumer), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = wrappers.map { record(it) },
            source = EventStreamSource.KAFKA,
        )
    }

    private fun backfillWrapper(
        event: Event,
        rootOperationId: String,
        dispatchedAt: DateTime = clock.currentDateTime(),
    ): EventWrapper<Event> = wrapperWithRop(event, rootOperationId, LoggingMdc.OPT_BACKFILL, dispatchedAt = dispatchedAt)

    private data class BackfillAndLiveEvents(val backfill: TestEvent, val live: TestEvent)

    private fun dispatchBackfillAndLiveEvents(): BackfillAndLiveEvents {
        val backfillEvent = TestEvent(1, "backfill")
        val liveEvent = TestEvent(2, "live")
        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = listOf(
                backfillWrapper(backfillEvent, rootOperationId = "com.faire.core.event.FooBackfill::1"),
                wrapperWithRop(liveEvent, rootOperationId = LIVE_ROOT_OPERATION_ID),
            ).map { record(it) },
            source = EventStreamSource.KAFKA,
        )
        return BackfillAndLiveEvents(backfillEvent, liveEvent)
    }

    private fun wrapperWithRop(
        event: Event,
        rootOperationId: String?,
        rootOperationType: String? = null,
        publisher: String = "backend",
        dispatchedAt: DateTime = clock.currentDateTime(),
        publisherRegion: String? = null,
    ): EventWrapper<Event> = EventWrapper(
        event = event,
        published_at = clock.currentDateTime(),
        dispatched_at = dispatchedAt,
        root_operation_id = rootOperationId,
        root_operation_type = rootOperationType,
        publisher = publisher,
        publisher_region = publisherRegion,
    )

    private fun record(eventWrapper: EventWrapper<*>): StreamRecord = StreamRecord(
        data = ByteBuffer.wrap(gson.toJson(eventWrapper).toByteArray()),
        approximateArrivalTimestamp = clock.currentInstant(),
    )

    private fun createDispatcher(
        singleEventConsumers: Set<SingleEventConsumer<*>>,
        batchEventConsumers: Set<BatchEventConsumer<*>>,
    ): StreamEventDispatcher = factory.create(
        streamId = "test-stream",
        logId = "test-log",
        consumerProviders = EventStreamConsumerProviders.of(
            streamName = TEST_EVENT_STREAM_NAME,
            eventConsumerConfigs = eventConsumerConfigs,
            singleEventConsumers = singleEventConsumers,
            batchEventConsumers = batchEventConsumers,
        ),
        retryHandler = NoopEventRetryStrategy,
    )
}

@Singleton
@TagProductArea(ProductArea.TEST)
@DefaultBackfillChunkSplitPolicy(BackfillChunkSplitPolicy.DO_NOT_SPLIT, reason = "test opt-out")
private class DoNotSplitTestEventConsumer @Inject constructor() : TestEventConsumer<TestEvent>()
