package com.faire.core.event

import com.amazonaws.services.dynamodbv2.model.AttributeValue
import com.amazonaws.services.dynamodbv2.model.Identity
import com.amazonaws.services.dynamodbv2.model.OperationType
import com.amazonaws.services.dynamodbv2.model.Record
import com.amazonaws.services.dynamodbv2.model.StreamRecord
import com.amazonaws.services.dynamodbv2.streamsadapter.model.RecordAdapter
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.loggingMetadata
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClock
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent
import com.google.inject.TypeLiteral
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProviderModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Optional

@TagProductArea(ProductArea.EVENTS)
internal class ExternalEventConsumerTest {
    @get:Rule
    var rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            EventEmptyMapBindingsModule,
            DefaultSettingsModule(),
            StreamEventDispatcherModule(),
            SingleEventConsumerModule.create<TestDynamoEventConsumer>(),
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindSeedData(object : TypeLiteral<Optional<RequestInformation>>() {})
                }
            },
            object : KAbstractModule() {
                override fun configure() {
                    bind<Transactor>().toInstance(FakeTransactor)
                }
            },
        )
        .build()

    @Inject
    private lateinit var streamEventDispatcherFactory: StreamEventDispatcher.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dynamoEventConsumer: TestDynamoEventConsumer

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var consumerProviders: AllEventConsumers

    private lateinit var streamEventDispatcher: StreamEventDispatcher

    @Before
    fun before() {
        streamEventDispatcher = streamEventDispatcherFactory.create(
            streamId = "test",
            logId = "test",
            consumerProviders = consumerProviders[StreamName("dynamo-event-tests")],
            retryHandler = object : EventRetryStrategy {
                override fun retryForDeserializationFailure(
                    eventWrapperBase64: String,
                    headers: Map<String, ByteArray>,
                ) {}
                override fun <E : Event> retryForConsumptionFailure(eventWrapper: EventWrapper<E>, consumerName: String) {}
            },
        )
    }

    @Test
    fun `consume dynamo change record`() {
        val record = makeTestRecord()
        val data = RecordAdapter(record).data

        dynamoEventConsumer.codeToRun = {
            assertThat(it).isEqualTo(record)
        }

        streamEventDispatcher.dispatchRecords(
            records = listOf(record(data)),
            source = StreamEventDispatcher.EventStreamSource.KAFKA,
        )

        assertThat(dynamoEventConsumer.consumes).isEqualTo(1)

        val spans = tracer.finishedSpans()

        assertThat(spans.map { it.operationName() })
            .isEqualTo(
                listOf(
                    "event.consume", // Event handler
                    "event.process", // Stream/shard processor dispatching to event consumers
                ),
            )

        val tags = spans.first().tags()
        if (tags != null) {
            assertThat(tags["resource.name"]).isEqualTo(dynamoEventConsumer.javaClass.name)
            assertThat(tags).containsAllEntriesOf(ProductArea.TEST.loggingMetadata)
        }

        val lastTags = spans.last().tags()
        if (lastTags != null) {
            assertThat(lastTags).containsAllEntriesOf(ProductArea.EVENTS.loggingMetadata)
            assertThat(lastTags["external"]).isEqualTo("true")
        }
    }

    private fun makeTestRecord(): Record {
        val token = Token.generate<RETAILER>().id
        val ttl = clock.currentInstant().plusSeconds(3600).epochSecond.toString()

        return Record()
            .withAwsRegion("us-east-1")
            .withEventID("event-id")
            .withEventName(OperationType.MODIFY.name)
            .withUserIdentity(
                Identity()
                    .withPrincipalId("test-principal-id")
                    .withType("identity-type"),
            )
            .withEventSource("aws:dynamodb")
            .withDynamodb(
                StreamRecord()
                    .withApproximateCreationDateTime(clock.currentDateTime().toDate())
                    .withKeys(
                        mutableMapOf<String, AttributeValue>()
                            .apply {
                                put("retailer_token", AttributeValue(token))
                            },
                    )
                    .withNewImage(
                        mutableMapOf<String, AttributeValue>()
                            .apply {
                                put("retailer_token", AttributeValue(token))
                                put("is_apparel_retailer", AttributeValue().withN("1"))
                                put("ttl", AttributeValue().withN(ttl))
                            },
                    )
                    .withOldImage(
                        mutableMapOf<String, AttributeValue>()
                            .apply {
                                put("retailer_token", AttributeValue(token))
                                put("is_apparel_retailer", AttributeValue().withN("0"))
                                put("ttl", AttributeValue().withN(ttl))
                            },
                    ),
            )
    }

    private fun record(byteBuffer: ByteBuffer): StreamEventDispatcher.StreamRecord {
        return StreamEventDispatcher.StreamRecord(
            approximateArrivalTimestamp = clock.currentInstant(),
            data = byteBuffer,
        )
    }
}

@EventStreamName("dynamo-event-tests")
@ExternalEventStream
private class TestDynamoEvent : DynamoDBChangeEvent()

@Singleton
@TagProductArea(ProductArea.TEST)
private class TestDynamoEventConsumer @Inject constructor() : SingleEventConsumer<TestDynamoEvent> {
    var consumes: Int = 0

    var codeToRun: (TestDynamoEvent) -> Unit = {}

    override fun consume(event: TestDynamoEvent) {
        codeToRun.invoke(event)
        consumes++
    }
}
