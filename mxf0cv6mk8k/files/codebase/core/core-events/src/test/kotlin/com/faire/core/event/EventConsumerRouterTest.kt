package com.faire.core.event

import com.faire.api.isBadRequest
import com.faire.api.isIllegalStateException
import com.faire.core.env.Env
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import io.opentracing.mock.MockTracer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val TEST_STREAM_NAME = StreamName("test-stream")
private const val VALID_EVENT_JSON = """{"event":{"id":"valid-event"}}"""
private const val MALFORMED_EVENT_JSON_MISSING_PAYLOAD = """{}"""
private const val BACKFILL_ROOT_OPERATION_ID = "com.faire.test.FooBackfill::1"
private const val CALLER_ROOT_OPERATION_ID = "caller-rop"
private const val BACKFILL_EVENT_JSON = """{"event":{"id":"valid-event"},""" +
    """"root_operation_id":"$BACKFILL_ROOT_OPERATION_ID","root_operation_type":"Backfill"}"""
private val VALID_EVENT = EventConsumerRouterTest.TestEvent(id = "valid-event")

@TagProductArea(ProductArea.EVENTS)
internal class EventConsumerRouterTest {

    private val consumedEvents = mutableListOf<TestEvent>()
    private val batchConsumedEvents = mutableListOf<List<TestEvent>>()

    private val singleConsumer = object : SingleEventConsumer<Event> {
        override fun consume(event: Event) {
            consumedEvents.add(event as TestEvent)
        }
    }

    private val batchConsumer = object : BatchEventConsumer<Event> {
        override fun consumeBatch(events: List<Event>) {
            batchConsumedEvents.add(events.map { it as TestEvent })
        }
    }

    private val namedSingleConsumer = FakeSingleEventConsumer()
    private val namedBatchConsumer = FakeBatchEventConsumer()
    private val otherNamedBatchConsumer = FakeOtherBatchEventConsumer()

    private val router = createRouter(
        singleEventConsumers = listOf(singleConsumer),
        batchEventConsumers = listOf(batchConsumer),
    )

    private val namedConsumersRouter = createRouter(
        singleEventConsumers = listOf(namedSingleConsumer),
        batchEventConsumers = listOf(namedBatchConsumer, otherNamedBatchConsumer),
    )

    @Test
    fun `valid events are delivered to both single and batch consumers`() {
        router.sendToConsumers(
            streamName = TEST_STREAM_NAME,
            eventJsonBlobs = listOf(VALID_EVENT_JSON),
        )

        assertThat(consumedEvents).containsExactly(VALID_EVENT)
        assertThat(batchConsumedEvents).containsExactly(listOf(VALID_EVENT))
    }

    @Test
    fun `an event with a null payload after deserialization throws once the rest of the batch is delivered`() {
        assertThatThrownBy {
            router.sendToConsumers(
                streamName = TEST_STREAM_NAME,
                eventJsonBlobs = listOf(MALFORMED_EVENT_JSON_MISSING_PAYLOAD),
            )
        }.isIllegalStateException().hasMessageContaining(TEST_STREAM_NAME.streamName)

        assertThat(consumedEvents).isEmpty()
        assertThat(batchConsumedEvents).containsExactly(listOf())
    }

    @Test
    fun `a malformed event in an otherwise valid batch still delivers the valid events before throwing`() {
        assertThatThrownBy {
            router.sendToConsumers(
                streamName = TEST_STREAM_NAME,
                eventJsonBlobs = listOf(VALID_EVENT_JSON, MALFORMED_EVENT_JSON_MISSING_PAYLOAD),
            )
        }.isIllegalStateException().hasMessageContaining(TEST_STREAM_NAME.streamName)

        assertThat(consumedEvents).containsExactly(VALID_EVENT)
        assertThat(batchConsumedEvents).containsExactly(listOf(VALID_EVENT))
    }

    @Test
    fun `a request without excluded consumers is delivered to every consumer and does not confirm an exclusion`() {
        val response = namedConsumersRouter.sendToConsumers(postEventsRequest(excludedConsumerNames = listOf()))

        assertThat(response.excludedConsumerNamesApplied).isNull()
        assertNamedConsumersReceived(
            single = listOf(VALID_EVENT),
            batch = listOf(VALID_EVENT),
            otherBatch = listOf(VALID_EVENT),
        )
    }

    @Test
    fun `a request with excluded consumers skips only those consumers and confirms the exclusion`() {
        val response = namedConsumersRouter.sendToConsumers(
            postEventsRequest(excludedConsumerNames = listOf("FakeOtherBatchEventConsumer")),
        )

        assertThat(response.excludedConsumerNamesApplied).isTrue()
        assertNamedConsumersReceived(single = listOf(VALID_EVENT), batch = listOf(VALID_EVENT), otherBatch = listOf())
    }

    @Test
    fun `excluding every batch consumer still delivers to the single event consumer`() {
        namedConsumersRouter.sendToConsumers(
            streamName = TEST_STREAM_NAME,
            eventJsonBlobs = listOf(VALID_EVENT_JSON),
            excludedConsumerNames = setOf("FakeBatchEventConsumer", "FakeOtherBatchEventConsumer"),
        )

        assertNamedConsumersReceived(single = listOf(VALID_EVENT), batch = listOf(), otherBatch = listOf())
    }

    @Test
    fun `consumers can be excluded by fully qualified class name`() {
        namedConsumersRouter.sendToConsumers(
            streamName = TEST_STREAM_NAME,
            eventJsonBlobs = listOf(VALID_EVENT_JSON),
            excludedConsumerNames = setOf(FakeSingleEventConsumer::class.java.name),
        )

        assertNamedConsumersReceived(single = listOf(), batch = listOf(VALID_EVENT), otherBatch = listOf(VALID_EVENT))
    }

    @Test
    fun `an unknown consumer name fails the request before any consumer runs`() {
        assertThatThrownBy {
            namedConsumersRouter.sendToConsumers(
                postEventsRequest(
                    excludedConsumerNames = listOf("FakeBatchEventConsumer", "FakeBatchEventConsumerTypo"),
                ),
            )
        }.isBadRequest(
            "No consumer named FakeBatchEventConsumerTypo on stream test-stream. Consumers: " +
                "${FakeSingleEventConsumer::class.java.name}, ${FakeBatchEventConsumer::class.java.name}, " +
                FakeOtherBatchEventConsumer::class.java.name,
        )

        assertNoNamedConsumerRan()
    }

    @Test
    fun `excluding every consumer on the stream fails the request`() {
        val excludedConsumerNames = listOf(
            "FakeSingleEventConsumer",
            "FakeBatchEventConsumer",
            "FakeOtherBatchEventConsumer",
        )

        assertThatThrownBy {
            namedConsumersRouter.sendToConsumers(postEventsRequest(excludedConsumerNames = excludedConsumerNames))
        }.isBadRequest("Excluded consumers ${excludedConsumerNames.toSet()} are every consumer on test-stream")

        assertNoNamedConsumerRan()
    }

    @Test
    fun `a request without a stream name fails as a bad request`() {
        assertThatThrownBy {
            namedConsumersRouter.sendToConsumers(PostEventsRequest(events = listOf(VALID_EVENT_JSON)))
        }.isBadRequest("eventStreamName is required")

        assertNoNamedConsumerRan()
    }

    @Test
    fun `a simple name shared by several consumers fails the request`() {
        val firstConsumer = FirstScope.SameNameConsumer()
        val secondConsumer = SecondScope.SameNameConsumer()
        val ambiguousRouter = createRouter(
            singleEventConsumers = listOf(),
            batchEventConsumers = listOf(firstConsumer, secondConsumer),
        )

        assertThatThrownBy {
            ambiguousRouter.sendToConsumers(postEventsRequest(excludedConsumerNames = listOf("SameNameConsumer")))
        }.isBadRequest(
            "Consumer name SameNameConsumer matches ${FirstScope.SameNameConsumer::class.java.name}, " +
                "${SecondScope.SameNameConsumer::class.java.name}, use one of these names",
        )

        assertThat(firstConsumer.consumedEvents).isEmpty()
        assertThat(secondConsumer.consumedEvents).isEmpty()
    }

    @Test
    fun `a fully qualified name excludes one of several consumers that share a simple name`() {
        val firstConsumer = FirstScope.SameNameConsumer()
        val secondConsumer = SecondScope.SameNameConsumer()
        val ambiguousRouter = createRouter(
            singleEventConsumers = listOf(),
            batchEventConsumers = listOf(firstConsumer, secondConsumer),
        )

        ambiguousRouter.sendToConsumers(
            postEventsRequest(excludedConsumerNames = listOf(SecondScope.SameNameConsumer::class.java.name)),
        )

        assertThat(firstConsumer.consumedEvents).containsExactly(VALID_EVENT)
        assertThat(secondConsumer.consumedEvents).isEmpty()
    }

    @Test
    fun `a class name shared by one generic consumer bound with different type arguments fails the request`() {
        val genericConsumerName = FakeGenericBatchEventConsumer::class.java.name
        val stringConsumer = FakeGenericBatchEventConsumer<String>()
        val intConsumer = FakeGenericBatchEventConsumer<Int>()
        val genericRouter = createGenericRouter(stringConsumer = stringConsumer, intConsumer = intConsumer)

        assertThatThrownBy {
            genericRouter.sendToConsumers(postEventsRequest(excludedConsumerNames = listOf(genericConsumerName)))
        }.isBadRequest(
            "Consumer name $genericConsumerName matches $genericConsumerName<java.lang.String>, " +
                "$genericConsumerName<java.lang.Integer>, use one of these names",
        )

        assertThat(stringConsumer.consumedEvents).isEmpty()
        assertThat(intConsumer.consumedEvents).isEmpty()
    }

    @Test
    fun `a full type name excludes one binding of a generic consumer bound with different type arguments`() {
        val stringConsumer = FakeGenericBatchEventConsumer<String>()
        val intConsumer = FakeGenericBatchEventConsumer<Int>()
        val genericRouter = createGenericRouter(stringConsumer = stringConsumer, intConsumer = intConsumer)

        genericRouter.sendToConsumers(
            postEventsRequest(
                excludedConsumerNames = listOf("${FakeGenericBatchEventConsumer::class.java.name}<java.lang.Integer>"),
            ),
        )

        assertThat(stringConsumer.consumedEvents).containsExactly(VALID_EVENT)
        assertThat(intConsumer.consumedEvents).isEmpty()
    }

    @Test
    fun `consumers run under the root operation shared by the event wrappers`() {
        val mdcRecordingConsumer = MdcRecordingConsumer()
        val mdcRouter = createRouter(
            singleEventConsumers = listOf(mdcRecordingConsumer),
            batchEventConsumers = listOf(),
        )

        LoggingMdc.withLoggingContext(mapOf(LoggingMdc.ROOT_OPERATION_ID_KEY to CALLER_ROOT_OPERATION_ID)) {
            mdcRouter.sendToConsumers(
                streamName = TEST_STREAM_NAME,
                eventJsonBlobs = listOf(BACKFILL_EVENT_JSON, BACKFILL_EVENT_JSON),
            )
        }

        assertThat(mdcRecordingConsumer.observedMdc).containsOnly(
            Triple(BACKFILL_ROOT_OPERATION_ID, LoggingMdc.OPT_BACKFILL, "event.process"),
        )
    }

    @Test
    fun `consumers keep the caller's root operation when the event wrappers do not share one`() {
        val mdcRecordingConsumer = MdcRecordingConsumer()
        val mdcRouter = createRouter(
            singleEventConsumers = listOf(mdcRecordingConsumer),
            batchEventConsumers = listOf(),
        )

        LoggingMdc.withLoggingContext(
            mapOf(
                LoggingMdc.ROOT_OPERATION_ID_KEY to CALLER_ROOT_OPERATION_ID,
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to LoggingMdc.OPT_GRPC,
            ),
        ) {
            mdcRouter.sendToConsumers(
                streamName = TEST_STREAM_NAME,
                eventJsonBlobs = listOf(BACKFILL_EVENT_JSON, VALID_EVENT_JSON),
            )
        }

        assertThat(mdcRecordingConsumer.observedMdc).containsOnly(
            Triple(CALLER_ROOT_OPERATION_ID, LoggingMdc.OPT_GRPC, "event.process"),
        )
    }

    @Test
    fun `excluded consumer names on a stream without consumers fail the request even in sandboxes`() {
        val sandboxRouter = createRouter(
            singleEventConsumers = listOf(),
            batchEventConsumers = listOf(),
            devOrSandbox = true,
        )

        assertThatThrownBy {
            sandboxRouter.sendToConsumers(postEventsRequest(excludedConsumerNames = listOf("FakeBatchEventConsumer")))
        }.isBadRequest("No consumer named FakeBatchEventConsumer on stream test-stream. Consumers: ")
    }

    private fun assertNamedConsumersReceived(
        single: List<TestEvent>,
        batch: List<TestEvent>,
        otherBatch: List<TestEvent>,
    ) {
        assertThat(namedSingleConsumer.consumedEvents).containsExactlyElementsOf(single)
        assertThat(namedBatchConsumer.consumedEvents).containsExactlyElementsOf(batch)
        assertThat(otherNamedBatchConsumer.consumedEvents).containsExactlyElementsOf(otherBatch)
    }

    private fun assertNoNamedConsumerRan() {
        assertNamedConsumersReceived(single = listOf(), batch = listOf(), otherBatch = listOf())
    }

    private fun createRouter(
        singleEventConsumers: List<SingleEventConsumer<*>>,
        batchEventConsumers: List<BatchEventConsumer<*>>,
        devOrSandbox: Boolean = false,
    ): EventConsumerRouter = createRouter(devOrSandbox) { eventConsumerConfigs ->
        EventStreamConsumerProviders.of(
            streamName = TEST_STREAM_NAME,
            eventConsumerConfigs = eventConsumerConfigs,
            singleEventConsumers = singleEventConsumers,
            batchEventConsumers = batchEventConsumers,
        )
    }

    private fun createGenericRouter(
        stringConsumer: FakeGenericBatchEventConsumer<String>,
        intConsumer: FakeGenericBatchEventConsumer<Int>,
    ): EventConsumerRouter = createRouter(devOrSandbox = false) { eventConsumerConfigs ->
        EventStreamConsumerProviders.of(
            streamName = TEST_STREAM_NAME,
            eventConsumerConfigs = eventConsumerConfigs,
            singleEventConsumerProviders = setOf(),
            batchEventConsumerProviders = setOf(
                EventConsumerProvider(object : TypeLiteral<FakeGenericBatchEventConsumer<String>>() {}) {
                    stringConsumer
                },
                EventConsumerProvider(object : TypeLiteral<FakeGenericBatchEventConsumer<Int>>() {}) { intConsumer },
            ),
        )
    }

    private fun createRouter(
        devOrSandbox: Boolean,
        eventStreamConsumerProvidersFactory: (EventConsumerConfigs) -> EventStreamConsumerProviders,
    ): EventConsumerRouter {
        val eventConsumerConfigs = mockk<EventConsumerConfigs>()
        val eventStreamConsumerProviders = eventStreamConsumerProvidersFactory(eventConsumerConfigs)
        every { eventConsumerConfigs.getEventClass(eventStreamConsumerProviders) } returns TestEvent::class.java

        return EventConsumerRouter(
            consumerConfigs = eventConsumerConfigs,
            eventConsumers = mockk<AllEventConsumers> {
                every { get(TEST_STREAM_NAME) } returns eventStreamConsumerProviders
            },
            gson = Gson(),
            env = mockk<Env> { every { isDevOrSandbox } returns devOrSandbox },
            tracer = MockTracer(),
        )
    }

    private fun postEventsRequest(excludedConsumerNames: List<String>): PostEventsRequest = PostEventsRequest(
        eventStreamName = TEST_STREAM_NAME.streamName,
        events = listOf(VALID_EVENT_JSON),
        excludedConsumerNames = excludedConsumerNames,
    )

    internal data class TestEvent(val id: String) : Event {
        override fun shardingKey(): String = id
    }

    private class FakeSingleEventConsumer : SingleEventConsumer<Event> {
        val consumedEvents = mutableListOf<TestEvent>()

        override fun consume(event: Event) {
            consumedEvents += event as TestEvent
        }
    }

    private open class FakeBatchEventConsumer : BatchEventConsumer<Event> {
        val consumedEvents = mutableListOf<TestEvent>()

        override fun consumeBatch(events: List<Event>) {
            events.mapTo(consumedEvents) { it as TestEvent }
        }
    }

    private class FakeOtherBatchEventConsumer : FakeBatchEventConsumer()

    private class MdcRecordingConsumer : SingleEventConsumer<Event> {
        val observedMdc = mutableListOf<Triple<String?, String?, String?>>()

        override fun consume(event: Event) {
            observedMdc += Triple(
                LoggingMdc.rootOperationId(),
                LoggingMdc.rootOperationType(),
                LoggingMdc.operationType(),
            )
        }
    }

    private class FakeGenericBatchEventConsumer<T> : FakeBatchEventConsumer()

    private object FirstScope {
        class SameNameConsumer : FakeBatchEventConsumer()
    }

    private object SecondScope {
        class SameNameConsumer : FakeBatchEventConsumer()
    }
}
