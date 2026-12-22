package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.event.EventSettings.MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS
import com.faire.core.event.RealStreamEventDispatcher.DispatchDecision
import com.faire.core.event.StreamEventDispatcher.EventStreamSource
import com.faire.core.event.StreamEventDispatcher.StreamRecord
import com.faire.core.event.TestEventConsumer.Companion.TEST_EVENT_STREAM_NAME
import com.faire.core.event.metrics.EventConsumerBatchSizeMetric
import com.faire.core.event.metrics.EventConsumerDelaySinceArrivalToKinesisMetric
import com.faire.core.event.metrics.EventConsumerLabelScope.Labels
import com.faire.core.event.metrics.EventConsumerProcessBatchDurationMetric
import com.faire.core.event.metrics.EventConsumerProcessEventHitsMetric
import com.faire.core.event.metrics.EventDispatchDecisionsMetric
import com.faire.core.event.metrics.EventRetryHitsMetric
import com.faire.core.event.metrics.OtherRegionEventSleepCountMetric
import com.faire.core.event.metrics.OtherRegionEventSleepDurationMetric
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.loggingMetadata
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClock
import com.faire.deadline.DeadlineProvider
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.priority.Priority
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.TypeLiteral
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Base64
import java.util.Optional

@TagProductArea(ProductArea.EVENTS)
@DisableInjectorCache
internal class RealStreamEventDispatcherTest {

    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestJobPublisherModule(),
            DefaultSettingsModule(),
            StreamEventDispatcherModule(),
            EventEmptyMapBindingsModule,
            MultiRegionTestEventConsumersModule,
            MultiRegionProtoTestEventConsumersModule,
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
    private lateinit var awsRegionProvider: Provider<AwsRegion>

    @Inject
    private lateinit var allRegionsEventConsumer: AllRegionsEventConsumer

    @Inject
    private lateinit var sameRegionEventConsumer: SameRegionEventConsumer

    @Inject
    private lateinit var otherRegionsEventConsumer: OtherRegionsEventConsumer

    @Inject
    private lateinit var sameRegionExternalEventConsumer: SameRegionExternalEventConsumer

    @Inject
    private lateinit var protoEventConsumer: TestProtoEventConsumer

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var deadlineProvider: DeadlineProvider

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var scopedRequestInformation: ActionScoped<Optional<RequestInformation>>

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS, 5_000L)
        RecordedMetrics.clear()
    }

    @Test
    fun `CONSUME_IN_ALL_REGIONS strategy will dispatch all events`() {
        val consumers = setOf(allRegionsEventConsumer)
        val dispatcher = createDispatcher(consumers, consumers)

        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")

        dispatcher.dispatchRecords(
            listOf(
                createRecord(eventFromSameRegion, awsRegionProvider.get().region),
                createRecord(eventFromAnotherRegion, "test-region"),
            ),
            EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumedSingleEvents)
            .containsExactlyInAnyOrder(eventFromSameRegion, eventFromAnotherRegion)
        // event processing is grouped by region
        assertThat(allRegionsEventConsumer.consumedBatchEvents)
            .containsExactlyInAnyOrder(listOf(eventFromSameRegion), listOf(eventFromAnotherRegion))

        // note: test consumers implement both single and batch consumer
        assertThatMetric(EventDispatchDecisionsMetric).withLabels(
            EventDispatchDecisionsMetric.Labels.STREAM_NAME withValue "test-event",
            EventDispatchDecisionsMetric.Labels.DISPATCH_DECISION withValue DispatchDecision.DISPATCH,
            EventDispatchDecisionsMetric.Labels.CONSUMER withValue allRegionsEventConsumer::class,
        ).hasCountOf(4)
    }

    @Test
    fun `CONSUME_IN_OTHER_REGIONS strategy will only dispatch events from other regions`() {
        val consumers = setOf(otherRegionsEventConsumer)
        val dispatcher = createDispatcher(consumers, consumers)

        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")

        dispatcher.dispatchRecords(
            listOf(
                createRecord(eventFromSameRegion, awsRegionProvider.get().region),
                createRecord(eventFromAnotherRegion, "test-region"),
            ),
            EventStreamSource.KAFKA,
        )

        val events = listOf(eventFromAnotherRegion)
        assertThat(otherRegionsEventConsumer.consumedSingleEvents).isEqualTo(events)
        assertThat(otherRegionsEventConsumer.consumedBatchEvents).containsExactly(events)

        // note: test consumers implement both single and batch consumer
        for (decisions in listOf(DispatchDecision.DISPATCH, DispatchDecision.REJECT_MULTI_REGION_STRATEGY)) {
            assertThatMetric(EventDispatchDecisionsMetric)
                .withLabels(
                    EventDispatchDecisionsMetric.Labels.STREAM_NAME withValue "test-event",
                    EventDispatchDecisionsMetric.Labels.DISPATCH_DECISION withValue decisions,
                    EventDispatchDecisionsMetric.Labels.CONSUMER withValue otherRegionsEventConsumer::class,
                ).hasCountOf(2)
        }

        assertThat(tracer.finishedSpans())
            .filteredOn { it.operationName() == "event.process" }
            .hasSize(2)
    }

    @Test
    fun `can deduce publisher and publisher region if an external event is PublisherAwareEvent`() {
        val consumers = setOf(sameRegionExternalEventConsumer)
        val dispatcher = createDispatcher(consumers, consumers)

        val eventFromAnotherRegion = TestExternalEvent(
            id = "eventFromAnotherRegion",
            publisher = "test_publisher",
            publisherRegion = "test_region",
        )
        val eventFromUnknownPublisher = TestExternalEvent(
            id = "eventFromSameRegion",
            publisherRegion = awsRegionProvider.get().region,
        )
        val eventFromUnknownRegion = TestExternalEvent(
            id = "eventFromUnknownRegion",
            publisher = "test_publisher",
        )

        dispatcher.dispatchRecords(
            listOf(
                createRecord(eventFromAnotherRegion),
                createRecord(eventFromUnknownPublisher),
                createRecord(eventFromUnknownRegion),
            ),
            EventStreamSource.KAFKA,
        )

        assertThat(sameRegionExternalEventConsumer.consumedSingleEvents).containsExactlyInAnyOrder(
            eventFromUnknownPublisher,
            eventFromUnknownRegion,
        )
        assertThat(sameRegionExternalEventConsumer.consumedBatchEvents).containsExactlyInAnyOrder(
            // event processing is grouped by region
            listOf(eventFromUnknownPublisher),
            listOf(eventFromUnknownRegion),
        )

        val spans = tracer.finishedSpans().filter { it.operationName() == "event.process" }
        assertThat(spans.map { it.tags()[EventMetricLabels.TAG_PUBLISHER] }).containsExactly(
            // generated by processing of `eventFromUnknownPublisher`
            "",
            "",
            // generated by processing of `eventFromUnknownRegion`
            "test_publisher",
            "test_publisher",
        )
        assertThat(spans.map { it.tags()[EventMetricLabels.TAG_PUBLISHER_REGION] }).containsExactly(
            // generated by processing of `eventFromUnknownPublisher`
            awsRegionProvider.get().region,
            awsRegionProvider.get().region,
            // generated by processing of `eventFromUnknownRegion`
            "",
            "",
        )
    }

    @Test
    fun `when consuming a burst of other region events for a single event consumer, will sleep per event`() {
        val now = clock.currentDateTime()
        val consumers = setOf(allRegionsEventConsumer)
        val dispatcher = createDispatcher(consumers, setOf())

        val event = TestEvent("event")

        dispatcher.dispatchRecords(
            listOf(
                createRecord(event, "other-region", now.minusSeconds(2)),
                createRecord(event, "other-region", now.minusSeconds(1)),
                createRecord(event, "other-region", now.minusSeconds(3)),
            ),
            EventStreamSource.KAFKA,
        )

        assertThat(clock.currentDateTime()).isEqualTo(now.plusSeconds(4))
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withLabels(
                OtherRegionEventSleepCountMetric.Labels.STREAM_NAME withValue "test-event",
            )
            .hasCountOf(3)
        // at t-0, we process an event that was published t-3 ago. We sleep 2 seconds
        // at time t+2, we process an event that was published t-2 ago. We sleep 1 second.
        // at time t+3, we process an event that was published t-1 ago. We sleep 1 second.
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withLabels(
                OtherRegionEventSleepDurationMetric.Labels.STREAM_NAME withValue "test-event",
            )
            .hasSumValueOf(4_000L)
    }

    @Test
    fun `successful consume`() {
        val eventWrapper = EventWrapper(
            TestEvent(1, "2"),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )

        createDispatcher(setOf(allRegionsEventConsumer), setOf()).dispatchRecords(
            records = listOf(record(eventWrapper)),
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(1)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(1)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `successful consume when no records`() {
        createDispatcher(setOf(allRegionsEventConsumer), setOf()).dispatchRecords(
            records = listOf(),
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(0)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(0)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `event processing is observable`() {
        val eventWrapper = EventWrapper(
            TestEvent(1, "2"),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )

        createDispatcher(setOf(allRegionsEventConsumer), setOf()).dispatchRecords(
            records = listOf(record(eventWrapper)),
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(1)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(1)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()

        val spans = tracer.finishedSpans()

        assertThat(spans.map { it.operationName() })
            .isEqualTo(
                listOf(
                    "event.consume", // Event handler
                    "event.process", // Stream/shard processor dispatching to event consumers
                ),
            )

        val firstTags = spans.first().tags()
        assertThat(firstTags).containsEntry("resource.name", allRegionsEventConsumer.javaClass.name)
        assertThat(firstTags).containsAllEntriesOf(ProductArea.TEST.loggingMetadata)

        val lastTags = spans.last().tags()
        assertThat(lastTags).containsAllEntriesOf(ProductArea.EVENTS.loggingMetadata)
        assertThat(lastTags).containsEntry("external", "false")

        val eventConsumerProcessEventHitsMetricAssert = assertThatMetric(EventConsumerProcessEventHitsMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PUBLISHER withValue "backend",
                Labels.EXTERNAL withValue false,
                Labels.PUBLISHER_REGION withValue "",
                Labels.PRIORITY withValue Priority.CRITICAL,
            )

        eventConsumerProcessEventHitsMetricAssert
            .withLabels(EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Success)
            .hasCountOf(1)

        eventConsumerProcessEventHitsMetricAssert
            .withLabels(EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Failed)
            .recordedNoMetrics()

        assertThatMetric(EventConsumerDelaySinceArrivalToKinesisMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PUBLISHER withValue "backend",
                Labels.EXTERNAL withValue false,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `failed consume retried by job`() {
        val eventWrapper = EventWrapper(
            TestEvent("test-stream", "2"),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )

        allRegionsEventConsumer.failNext = true

        createDispatcher(setOf(allRegionsEventConsumer), setOf()).dispatchRecords(
            records = listOf(record(eventWrapper)),
            source = EventStreamSource.KAFKA,
        )

        assertThat(TestErrorAppender.removeMessagesContaining("failed to consume")).isTrue()

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(0)
        jobPublisher.processJobs()

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(2) // single and batch

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(1)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `failed deserialize triggers a retry`() {
        val eventWrapper = EventWrapper(
            IncompatibleTestEvent(3.14f),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )

        createDispatcher(setOf(allRegionsEventConsumer), setOf()).dispatchRecords(
            records = listOf(record(eventWrapper)),
            source = EventStreamSource.KAFKA,
        )

        assertThat(TestErrorAppender.removeMessagesContaining("Failed to deserialize")).isTrue()
        assertThat(jobPublisher.publishedJobs<EventRetryJob>()).hasSize(1)
        assertThat(allRegionsEventConsumer.consumes).isEqualTo(0)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(1)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `failed deserialize stores stream record headers in retry job`() {
        val eventWrapper = EventWrapper(
            IncompatibleTestEvent(3.14f),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )
        val record = record(eventWrapper).copy(headers = mapOf("x-event-wrapper" to "proto".toByteArray()))

        createDispatcher(setOf(allRegionsEventConsumer), setOf()).dispatchRecords(
            records = listOf(record),
            source = EventStreamSource.KAFKA,
        )

        assertThat(TestErrorAppender.removeMessagesContaining("Failed to deserialize")).isTrue()
        val retryJob = jobPublisher.publishedJobs<EventRetryJob>().single()
        assertThat(retryJob.headers).containsOnlyKeys("x-event-wrapper")
        assertThat(String(retryJob.headers.getValue("x-event-wrapper"))).isEqualTo("proto")
        assertThat(retryJob.eventWrapperBase64).isEqualTo(
            Base64.getEncoder().encodeToString(record.data.duplicate().array()),
        )
    }

    @Test
    fun `failed proto deserialize retries with original raw bytes`() {
        val dispatcher = createDispatcher(
            singleEventConsumers = setOf(protoEventConsumer),
            batchEventConsumers = setOf(protoEventConsumer),
        )
        val invalidProtoPayload = byteArrayOf(
            0x0, // magic byte
            0x0,
            0x0,
            0x30,
            0x39, // schema id
            0x2, // one message index
            0x0, // index 0
            0x08, // tag 1, varint
            0x96.toByte(), // malformed varint (truncated)
        )
        val record = StreamRecord(
            approximateArrivalTimestamp = clock.currentInstant(),
            data = ByteBuffer.wrap(invalidProtoPayload),
            headers = mapOf("x-event-wrapper" to "proto".toByteArray()),
        )

        dispatcher.dispatchRecords(
            records = listOf(record),
            source = EventStreamSource.KAFKA,
        )

        assertThat(TestErrorAppender.removeMessagesContaining("Failed to deserialize")).isTrue()
        val retryJob = jobPublisher.publishedJobs<EventRetryJob>().single()
        assertThat(retryJob.eventWrapperBase64).isEqualTo(
            Base64.getEncoder().encodeToString(invalidProtoPayload),
        )
    }

    @Test
    fun `successful proto consume decodes wire payload and reconstructs wrapper metadata from headers`() {
        val consumers = setOf(protoEventConsumer)
        val dispatcher = createDispatcher(
            singleEventConsumers = consumers,
            batchEventConsumers = consumers,
            streamName = StreamName("proto_test-proto-event"),
        )
        val now = clock.currentDateTime()
        val protoEvent = TestProtoEvent(
            proto = TestEventProtoPayload(
                eventId = "event-1",
                shardKey = "test-proto-event",
            ),
        )
        val payload = protoEventRecord(protoEvent.proto)
        val headers = mapOf(
            "published_at_ms" to now.minusMinutes(2).millis.toString().toByteArray(),
            "dispatched_at_ms" to now.minusMinutes(1).millis.toString().toByteArray(),
            "root_operation_id" to "rop_123".toByteArray(),
            "root_operation_type" to "event.process".toByteArray(),
            "publisher" to "core-events".toByteArray(),
            "publisher_region" to "us-east-1".toByteArray(),
            "publisher_environment" to "test".toByteArray(),
        )

        dispatcher.dispatchRecords(
            records = listOf(
                StreamRecord(
                    approximateArrivalTimestamp = clock.currentInstant(),
                    data = ByteBuffer.wrap(payload),
                    headers = headers,
                ),
            ),
            source = EventStreamSource.KAFKA,
        )

        assertThat(protoEventConsumer.consumedSingleEvents).containsExactly(protoEvent)
        assertThat(protoEventConsumer.consumedBatchEvents).containsExactly(listOf(protoEvent))
    }

    @Test
    fun `multi consumer failure creates multiple retry jobs`() {
        val eventWrapper = EventWrapper(
            TestEvent(1, "2"),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )

        allRegionsEventConsumer.failNext = true
        sameRegionEventConsumer.failNext = true

        createDispatcher(setOf(allRegionsEventConsumer, sameRegionEventConsumer), setOf()).dispatchRecords(
            records = listOf(record(eventWrapper)),
            source = EventStreamSource.KAFKA,
        )

        assertThat(TestErrorAppender.removeMessagesContaining("failed to consume")).isTrue()

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(0)
        assertThat(sameRegionEventConsumer.consumes).isEqualTo(0)
        val numJobsProcessed = jobPublisher.processJobsOfType(EventRetryJob::class.java)

        assertThat(numJobsProcessed).isEqualTo(2)
        assertThat(allRegionsEventConsumer.consumes).isEqualTo(2) // single and batch
        assertThat(sameRegionEventConsumer.consumes).isEqualTo(2) // single and batch

        val eventConsumerProcessEventHitsMetricAssert = assertThatMetric(EventConsumerProcessEventHitsMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PUBLISHER withValue "backend",
                Labels.EXTERNAL withValue false,
                Labels.PUBLISHER_REGION withValue "",
                Labels.PRIORITY withValue Priority.CRITICAL,
            )

        eventConsumerProcessEventHitsMetricAssert
            .withLabels(EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Failed)
            .hasCountOf(1)

        eventConsumerProcessEventHitsMetricAssert
            .withLabels(EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Success)
            .hasCountOf(0)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(1)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `consumer failure does not block other consumers and only retries failed consumer`() {
        failOneInMultiConsumer(allRegionsEventConsumer, sameRegionEventConsumer, 1L)
        allRegionsEventConsumer.clear()
        sameRegionEventConsumer.clear()
        failOneInMultiConsumer(sameRegionEventConsumer, allRegionsEventConsumer, 2L)
    }

    private fun failOneInMultiConsumer(consumerToFail: TestEventConsumer<*>, consumerToPass: TestEventConsumer<*>, recordsSize: Long) {
        val eventWrapper = EventWrapper(
            TestEvent(1, "2"),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )

        consumerToFail.failNext = true

        createDispatcher(setOf(consumerToFail, consumerToPass), setOf()).dispatchRecords(
            records = listOf(record(eventWrapper)),
            source = EventStreamSource.KAFKA,
        )

        assertThat(TestErrorAppender.removeMessagesContaining("failed to consume")).isTrue()

        assertThat(consumerToFail.consumes).isEqualTo(0)
        assertThat(consumerToPass.consumes).isEqualTo(1)
        jobPublisher.processJobs()

        assertThat(consumerToFail.consumes).isEqualTo(2) // Single and batch

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(recordsSize)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `deadline exceeded in consuming`() {
        val eventWrapper = EventWrapper(
            TestEvent(1, "2"),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )

        allRegionsEventConsumer.codeToRun = {
            // Just asserts that the deadline was correctly set at the start of consuming, since deadlines are cooperative.
            clock.advance(StreamEventDispatcher.EVENT_CONSUMER_DEADLINE.toMillis())
            assertThat(clock.currentInstant()).isEqualTo(deadlineProvider.get())
            clock.advance(1)
            assertThat(clock.currentInstant()).isAfter(deadlineProvider.get())
        }

        // Test twice - deadline should be set correctly when starting each event.
        val dispatcher = createDispatcher(setOf(allRegionsEventConsumer), setOf())

        repeat(2) {
            dispatcher.dispatchRecords(
                records = listOf(record(eventWrapper), record(eventWrapper)),
                source = EventStreamSource.KAFKA,
            )
        }

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(4)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(4)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `batch consumer is observable`() {
        val events = listOf(
            EventWrapper(
                TestEvent(1, "1"),
                published_at = clock.currentDateTime(),
                dispatched_at = clock.currentDateTime(),
                root_operation_id = null,
                root_operation_type = null,
                publisher = "failed-publisher",
                publisher_region = null,
            ),
            EventWrapper(
                TestEvent(2, "2"),
                published_at = clock.currentDateTime(),
                dispatched_at = clock.currentDateTime(),
                root_operation_id = null,
                root_operation_type = null,
                publisher = "failed-publisher",
                publisher_region = null,
            ),
            EventWrapper(
                TestEvent(3, "3"),
                published_at = clock.currentDateTime(),
                dispatched_at = clock.currentDateTime(),
                root_operation_id = null,
                root_operation_type = null,
                publisher = "success-publisher",
                publisher_region = null,
            ),
            EventWrapper(
                TestEvent(4, "4"),
                published_at = clock.currentDateTime(),
                dispatched_at = clock.currentDateTime(),
                root_operation_id = null,
                root_operation_type = null,
                publisher = "success-publisher",
                publisher_region = null,
            ),
        )

        // Make the batch consumer fail the first batch. The single-event consumer shouldn't fail.
        allRegionsEventConsumer.failNext = true

        createDispatcher(setOf(sameRegionEventConsumer), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = events.map { record(it) },
            source = EventStreamSource.KAFKA,
        )

        assertThat(sameRegionEventConsumer.consumes).isEqualTo(4)
        assertThat(allRegionsEventConsumer.consumes).isEqualTo(2)

        // There should be 2 successful consumes, and 2 failed consumes.
        val eventConsumerProcessEventHitsMetricAssert = assertThatMetric(EventConsumerProcessEventHitsMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.EXTERNAL withValue false,
                Labels.PUBLISHER_REGION withValue "",
                Labels.PRIORITY withValue Priority.CRITICAL,
            )

        eventConsumerProcessEventHitsMetricAssert
            .withLabels(
                Labels.PUBLISHER withValue "success-publisher",
                EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Success,
            )
            .hasCountOf(2)

        eventConsumerProcessEventHitsMetricAssert
            .withLabels(
                Labels.PUBLISHER withValue "failed-publisher",
                EventConsumerProcessEventHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Failed,
            )
            .hasCountOf(2)

        // Each failed event should retry individually.
        assertThat(jobPublisher.publishedJobs<EventRetryJob>()).hasSize(2)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(4)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `batch consumer gets retried`() {
        val events = listOf(
            EventWrapper(
                TestEvent(1, "1"),
                published_at = clock.currentDateTime(),
                dispatched_at = clock.currentDateTime(),
                root_operation_id = null,
                root_operation_type = null,
                publisher = "failed-publisher",
                publisher_region = null,
            ),
            EventWrapper(
                TestEvent(2, "2"),
                published_at = clock.currentDateTime(),
                dispatched_at = clock.currentDateTime(),
                root_operation_id = null,
                root_operation_type = null,
                publisher = "failed-publisher",
                publisher_region = null,
            ),
        )

        allRegionsEventConsumer.failNext = true

        createDispatcher(setOf(), setOf(allRegionsEventConsumer)).dispatchRecords(
            records = events.map { record(it) },
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(0)
        assertThat(jobPublisher.publishedJobs<EventRetryJob>()).hasSize(2)

        // Process the retry jobs.
        jobPublisher.processJobs()
        assertThat(allRegionsEventConsumer.consumes).isEqualTo(4) // batch and single

        assertThatMetric(EventRetryHitsMetric)
            .withLabels(
                EventRetryHitsMetric.Labels.STATUS withValue EventMetricLabels.Status.Success,
                EventRetryHitsMetric.Labels.STREAM_NAME withValue "test-event",
                EventRetryHitsMetric.Labels.PUBLISHER withValue "failed-publisher",
                EventRetryHitsMetric.Labels.EXTERNAL withValue false,
            )
            .hasCountOf(2)

        // Verify the single-event consumer only processed each record once.
        assertThat(allRegionsEventConsumer.consumes).isEqualTo(4) // single and batch

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(2)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `event consumer is action scoped`() {
        val eventWrapper = EventWrapper(
            TestEvent(1, "2"),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )

        allRegionsEventConsumer.codeToRun = {
            assertThat(actionScope.inScope()).isTrue()
            assertThat(scopedRequestInformation.get().isEmpty).isTrue()
        }

        createDispatcher(setOf(allRegionsEventConsumer), setOf()).dispatchRecords(
            records = listOf(record(eventWrapper)),
            source = EventStreamSource.KAFKA,
        )

        assertThat(allRegionsEventConsumer.consumes).isEqualTo(1)

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasSumValueOf(1)

        assertThatMetric(EventConsumerProcessBatchDurationMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `event batch metrics are recorded correctly`() {
        val eventWrappers = listOf(1, 2, 3)
            .map { eventId ->
                EventWrapper(
                    event = TestEvent(
                        shardingKey = eventId,
                        id = eventId.toString(),
                    ),
                    published_at = clock.currentDateTime(),
                    dispatched_at = clock.currentDateTime(),
                    root_operation_id = null,
                    root_operation_type = null,
                    publisher = "backend",
                    publisher_region = null,
                )
            }
            .map { record(it) }

        createDispatcher(setOf(allRegionsEventConsumer), setOf()).dispatchRecords(
            records = eventWrappers,
            source = EventStreamSource.KAFKA,
        )

        assertThatMetric(EventConsumerBatchSizeMetric)
            .withLabelsFrom(ProductArea.TEST)
            .withLabels(
                Labels.STREAM_NAME withValue "test-event",
                Labels.IS_KAFKA withValue true,
                Labels.PRIORITY withValue Priority.CRITICAL,
            )
            .hasCountOf(1)
            .hasMaxValueOf(3)
            .hasMinValueOf(3)
            .hasSumValueOf(3)
    }

    private fun record(eventWrapper: EventWrapper<*>): StreamRecord {
        return StreamRecord(
            data = ByteBuffer.wrap(gson.toJson(eventWrapper).toByteArray()),
            approximateArrivalTimestamp = clock.currentInstant(),
        )
    }

    private data class IncompatibleTestEvent(
        val someFloat: Float,
    ) : Event {
        override fun shardingKey(): String = "test"
    }

    private fun createDispatcher(
        singleEventConsumers: Set<SingleEventConsumer<*>>,
        batchEventConsumers: Set<BatchEventConsumer<*>>,
        streamName: StreamName = TEST_EVENT_STREAM_NAME,
    ): StreamEventDispatcher {
        val consumerProviders = EventStreamConsumerProviders.of(
            streamName = streamName,
            eventConsumerConfigs = eventConsumerConfigs,
            singleEventConsumers = singleEventConsumers,
            batchEventConsumers = batchEventConsumers,
        )
        return factory.create(
            streamId = "test-stream",
            logId = "test-log",
            consumerProviders = consumerProviders,
            retryHandler = object : EventRetryStrategy {
                override fun retryForDeserializationFailure(
                    eventWrapperBase64: String,
                    headers: Map<String, ByteArray>,
                ) {
                    jobPublisher.publish(
                        job = EventRetryJob(TEST_EVENT_STREAM_NAME, eventWrapperBase64, null, headers),
                    )
                }
                override fun <E : Event> retryForConsumptionFailure(eventWrapper: EventWrapper<E>, consumerName: String) {
                    val eventWrapperBase64 = gson.toJson(eventWrapper).encodeUtf8().base64()
                    jobPublisher.publish(
                        job = EventRetryJob(TEST_EVENT_STREAM_NAME, eventWrapperBase64, consumerName),
                    )
                }
            },
        )
    }

    private fun createRecord(
        event: Event,
        publisherRegion: String? = null,
        dispatchedAt: DateTime? = clock.currentDateTime(),
    ): StreamRecord {
        val data: Any = if (event is TestExternalEvent) {
            event
        } else {
            EventWrapper(
                event = event,
                published_at = clock.currentDateTime(),
                dispatched_at = dispatchedAt,
                root_operation_id = null,
                root_operation_type = null,
                publisher = null,
                publisher_region = publisherRegion,
            )
        }

        return StreamRecord(
            clock.currentInstant(),
            ByteBuffer.wrap(gson.toJson(data).toByteArray()),
        )
    }

    private fun protoEventRecord(message: TestEventProtoPayload): ByteArray {
        val wireBytes = message.encode()
        val header = byteArrayOf(0x0, 0x0, 0x0, 0x30, 0x39) // magic byte + schema id (12345)
        val messageIndexes = byteArrayOf(0x2, 0x0) // [0] encoded as zig-zag varints
        return header + messageIndexes + wireBytes
    }
}
