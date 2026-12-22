package com.faire.core.event.e2e.publishing

import com.faire.common.grpc.TestGrpcCall
import com.faire.core.env.ConfigVars
import com.faire.core.env.ServiceName
import com.faire.core.event.EventBackfillClient
import com.faire.core.event.EventBackfillClientFactory
import com.faire.core.event.EventEmptyMapBindingsModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.EventWrapper
import com.faire.core.event.PostEventsRequest
import com.faire.core.event.PostEventsResponse
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.SingleEventConsumer
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.event.StartNamedEntityBackfillRequest
import com.faire.core.event.StartNamedEntityBackfillResponse
import com.faire.core.event.e2e.E2EEventBusConfigKey
import com.faire.core.event.e2e.E2EEventBusModule
import com.faire.core.event.e2e.E2EEventConsumptionFutureCollector
import com.faire.core.event.e2e.InternalE2EEventsClient
import com.faire.core.event.e2e.LocalInternalE2EEventsClient
import com.faire.core.event.e2e.TestE2EEvent
import com.faire.core.event.e2e.TestE2EEvent.Companion.TEST_EVENT_STREAM
import com.faire.core.event.e2e.publishing.E2EEventPublishingPublishedCountMetric.BACKEND_SERVICE_URL
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.faire.vendor.datadog.FakeDatadogApiModule
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.net.ConnectException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@TagProductArea(ProductArea.E2E)
@DisableInjectorCache
internal class RealE2EEventServiceEventPublisherTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            E2EEventBusModule,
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

                    install(SingleEventConsumerModule.create<CountingLocalEventConsumer>())
                    install(EventPublisherModule.create<TestE2EEvent>())

                    bind<EventBackfillClientFactory>().to<TestEventBackfillClientFactory>()
                    bind<InternalE2EEventsClient>().to<LocalInternalE2EEventsClient>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var eventBackfillClientFactory: EventBackfillClientFactory

    @Inject
    private lateinit var countingLocalEventConsumer: CountingLocalEventConsumer

    @Inject
    private lateinit var e2EEventConsumptionFutureCollector: ActionScopedOptional<E2EEventConsumptionFutureCollector>

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventServiceEventPublisher: RealE2EEventServiceEventPublisher

    @Before
    fun setup() {
        configVars.overrideConfigValue(
            E2EEventBusConfigKey.E2E_EVENT_BUS_SERVICE_URLS,
            "$SERVICE_URL_1,$SERVICE_URL_2",
        )
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `skip publishing to matching service name`() {
        configVars.overrideConfigValue(
            E2EEventBusConfigKey.E2E_EVENT_BUS_SERVICE_URLS,
            "$SERVICE_URL_1,$SERVICE_URL_2,http://test-worker/",
        )

        actionScoper.with(initialSeedData = mapOf()) {
            eventServiceEventPublisher.publish(TestE2EEvent("test-event"))
            eventServiceEventPublisher.publish(TestE2EEvent("test-event"))

            awaitEndOfActionJoins()
        }

        verifyEventsProcessed()
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `publish sequentially, in action scope`() {
        actionScoper.with(initialSeedData = mapOf()) {
            eventServiceEventPublisher.publish(TestE2EEvent("test-event"))
            eventServiceEventPublisher.publish(TestE2EEvent("test-event"))

            awaitEndOfActionJoins()
        }

        verifyEventsProcessed()
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `publish sequentially, out of action scope`() {
        eventServiceEventPublisher.publish(TestE2EEvent("test-event"))
        eventServiceEventPublisher.publish(TestE2EEvent("test-event"))

        verifyEventsProcessed()
    }

    @Test(timeout = 500) // timeout after 500ms
    fun `publish in batch, in action scope`() {
        actionScoper.with(initialSeedData = mapOf()) {
            eventServiceEventPublisher.publish(TestE2EEvent("test-event"), TestE2EEvent("test-event"))

            awaitEndOfActionJoins()
        }

        verifyEventsProcessed()
    }

    @Test
    fun `verify metrics are correctly published`() {
        eventServiceEventPublisher.publish(TestE2EEvent("test-event"), TestE2EEvent("test-event"))
        verifyEventsProcessed()

        // Published one batch of two events.
        assertThatMetric(E2EEventPublishingBatchSizeMetric)
            .withLabels(
                E2EEventPublishingBatchSizeMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
            )
            .hasSumValueOf(2)
            .hasCountOf(1)

        assertThatMetric(E2EEventPublishingPublishedCountMetric)
            .withLabels(
                E2EEventPublishingPublishedCountMetric.Labels.SERVICE_URL withValue BACKEND_SERVICE_URL,
                E2EEventPublishingPublishedCountMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                E2EEventPublishingPublishedCountMetric.Labels.SUCCESS withValue true,
            )
            .hasCountOf(1)

        assertThatMetric(E2EEventPublishingPublishedCountMetric)
            .withLabels(
                E2EEventPublishingPublishedCountMetric.Labels.SERVICE_URL withValue SERVICE_URL_1,
                E2EEventPublishingPublishedCountMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                E2EEventPublishingPublishedCountMetric.Labels.SUCCESS withValue true,
            )
            .hasCountOf(1)

        assertThatMetric(E2EEventPublishingPublishedCountMetric)
            .withLabels(
                E2EEventPublishingPublishedCountMetric.Labels.SERVICE_URL withValue SERVICE_URL_2,
                E2EEventPublishingPublishedCountMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                E2EEventPublishingPublishedCountMetric.Labels.SUCCESS withValue false,
            )
            .hasCountOf(2)

        assertThat(setOf(BACKEND_SERVICE_URL, SERVICE_URL_1, SERVICE_URL_2)).allSatisfy { serviceUrl ->
            assertThatMetric(E2EEventPublishingDelayMetric)
                .withLabels(
                    E2EEventPublishingDelayMetric.Labels.SERVICE_URL withValue serviceUrl,
                    E2EEventPublishingDelayMetric.Labels.STREAM_NAME withValue TEST_EVENT_STREAM,
                )
                .hasCountAtLeastOf(1)
                .hasSumAtLeastOf(1)
        }
    }

    private fun verifyEventsProcessed() {
        val testEventService =
            eventBackfillClientFactory.createByUrl(SERVICE_URL_1) as EventRecordingService
        val exceptionThrowingService =
            eventBackfillClientFactory.createByUrl(SERVICE_URL_2) as EventRecordingService

        assertThat(testEventService.calls[TEST_EVENT_STREAM]).hasSize(2)

        // Service throwing IOExceptions should get some retries.
        assertThat(exceptionThrowingService.calls[TEST_EVENT_STREAM]).hasSizeGreaterThan(2)

        // The internal consumer should receive both TestEvent events as well.
        assertThat(countingLocalEventConsumer.consumed.get()).isEqualTo(2)
    }

    private fun awaitEndOfActionJoins() {
        e2EEventConsumptionFutureCollector.getOrThrow().joinAll(Duration.ofMillis(200))
    }

    private fun RealE2EEventServiceEventPublisher.publish(vararg events: TestE2EEvent) {
        publishEvents(
            streamName = TestE2EEvent.STREAM_NAME,
            eventWrappers = events.map { event ->
                EventWrapper(
                    event = event,
                    published_at = clock.currentDateTime(),
                    dispatched_at = clock.currentDateTime(),
                    root_operation_id = null,
                    root_operation_type = null,
                    publisher = "test",
                    publisher_region = null,
                )
            },
        )
    }
}

private abstract class EventRecordingService : EventBackfillClient {
    val calls = ConcurrentHashMap<String, MutableList<String>>()

    protected fun recordCall(request: PostEventsRequest) {
        calls.merge(request.eventStreamName!!, request.events.toMutableList()) { left, right ->
            left += right
            left
        }
    }

    override fun StartNamedEntityBackfill(): GrpcCall<StartNamedEntityBackfillRequest, StartNamedEntityBackfillResponse> {
        throw UnsupportedOperationException("StartNamedEntityBackfill not implemented in EventRecordingService")
    }
}

@DisableInjectorCache
private class ExceptionThrowingService : EventRecordingService() {
    override fun PostEvents(): GrpcCall<PostEventsRequest, PostEventsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            super.recordCall(request)
            throw ConnectException("Service does not support GRPC")
        }
    }
}

@DisableInjectorCache
private class TestEventService : EventRecordingService() {
    override fun PostEvents(): GrpcCall<PostEventsRequest, PostEventsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            super.recordCall(request)

            PostEventsResponse()
        }
    }
}

private const val SERVICE_URL_1 = "http://localhost:8080/"
private const val SERVICE_URL_2 = "http://localhost:9090/"

@Singleton
@DisableInjectorCache
private class TestEventBackfillClientFactory @Inject constructor() : EventBackfillClientFactory {
    private val clientCache = ConcurrentHashMap<String, EventBackfillClient>()

    override fun createByName(serviceName: String): EventBackfillClient {
        throw AssertionError("createByName should not be called in this test")
    }

    override fun createByUrl(serviceUrl: String): EventBackfillClient {
        return clientCache.getOrPut(serviceUrl) {
            when (serviceUrl) {
                SERVICE_URL_1 -> TestEventService()
                SERVICE_URL_2 -> ExceptionThrowingService()
                else -> throw AssertionError("Unrecognized url $serviceUrl")
            }
        }
    }
}

@Singleton
@TagProductArea(ProductArea.E2E)
@DisableInjectorCache
private class CountingLocalEventConsumer @Inject constructor() : SingleEventConsumer<TestE2EEvent> {
    val consumed = AtomicLong(0)

    override fun consume(event: TestE2EEvent) {
        consumed.incrementAndGet()
    }
}
