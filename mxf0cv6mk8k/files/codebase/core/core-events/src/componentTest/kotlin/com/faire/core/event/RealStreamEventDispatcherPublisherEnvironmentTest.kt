package com.faire.core.event

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.event.RealStreamEventDispatcher.DispatchDecision
import com.faire.core.event.StreamEventDispatcher.EventStreamSource
import com.faire.core.event.StreamEventDispatcher.StreamRecord
import com.faire.core.event.TestEventConsumer.Companion.TEST_EVENT_STREAM_NAME
import com.faire.core.event.metrics.EventDispatchDecisionsMetric
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClock
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.settings.DefaultSettingsModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import misk.scope.ActionScopedProviderModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Optional

@TagProductArea(ProductArea.EVENTS)
@DisableInjectorCache
internal class RealStreamEventDispatcherPublisherEnvironmentTest {

    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestJobPublisherModule(),
            DefaultSettingsModule(),
            StreamEventDispatcherModule(),
            EventEmptyMapBindingsModule,
            MultiRegionTestEventConsumersModule,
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
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var env: FakeEnv

    @Before
    fun setup() {
        RecordedMetrics.clear()
    }

    @Test
    fun `dispatches events from other environments outside of prerelease and staging2`() {
        val matchingEvent = TestEvent("matchingEvent")
        val otherEnvironmentEvent = TestEvent("otherEnvironmentEvent")

        dispatch(
            Env.PRODUCTION,
            createRecord(matchingEvent, publisherEnvironment = Env.PRODUCTION),
            createRecord(otherEnvironmentEvent, publisherEnvironment = Env.STAGING2),
        )

        assertThat(allRegionsEventConsumer.consumedSingleEvents)
            .containsExactlyInAnyOrder(matchingEvent, otherEnvironmentEvent)
        assertThatRejectedForPublisherEnvironment().hasCountOf(0)
    }

    @Test
    fun `discards events from other environments in prerelease`() {
        val matchingEvent = TestEvent("matchingEvent")
        val otherEnvironmentEvent = TestEvent("otherEnvironmentEvent")
        val untaggedEvent = TestEvent("untaggedEvent")

        dispatch(
            Env.PRERELEASE,
            createRecord(matchingEvent, publisherEnvironment = Env.PRERELEASE),
            createRecord(otherEnvironmentEvent, publisherEnvironment = Env.STAGING2),
            createRecord(untaggedEvent),
        )

        assertThat(allRegionsEventConsumer.consumedSingleEvents)
            .containsExactlyInAnyOrder(matchingEvent, untaggedEvent)
        // the test consumer is registered as both a single and a batch consumer, so the rejection is counted twice
        assertThatRejectedForPublisherEnvironment().hasCountOf(2)
    }

    private fun assertThatRejectedForPublisherEnvironment() =
        assertThatMetric(EventDispatchDecisionsMetric).withLabels(
            EventDispatchDecisionsMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM_NAME.streamName,
            EventDispatchDecisionsMetric.Labels.DISPATCH_DECISION withValue DispatchDecision.REJECT_PUBLISHER_ENVIRONMENT,
            EventDispatchDecisionsMetric.Labels.CONSUMER withValue allRegionsEventConsumer::class,
        )

    private fun dispatch(envName: String, vararg records: StreamRecord) {
        val consumers = setOf(allRegionsEventConsumer)
        val consumerProviders = EventStreamConsumerProviders.of(
            streamName = TEST_EVENT_STREAM_NAME,
            eventConsumerConfigs = eventConsumerConfigs,
            singleEventConsumers = consumers,
            batchEventConsumers = consumers,
        )
        val dispatcher = factory.create(
            streamId = "test-stream",
            logId = "test-log",
            consumerProviders = consumerProviders,
            retryHandler = object : EventRetryStrategy {
                override fun retryForDeserializationFailure(
                    eventWrapperBase64: String,
                    headers: Map<String, ByteArray>,
                ) = Unit

                override fun <E : Event> retryForConsumptionFailure(
                    eventWrapper: EventWrapper<E>,
                    consumerName: String,
                ) = Unit
            },
        )

        env.of(envName) {
            dispatcher.dispatchRecords(records.toList(), EventStreamSource.KAFKA)
        }
    }

    private fun createRecord(event: Event, publisherEnvironment: String? = null): StreamRecord {
        val eventWrapper = EventWrapper(
            event = event,
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = null,
            publisher_region = null,
            publisher_environment = publisherEnvironment,
        )

        return StreamRecord(
            clock.currentInstant(),
            ByteBuffer.wrap(gson.toJson(eventWrapper).toByteArray()),
        )
    }
}
