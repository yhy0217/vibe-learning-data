package com.faire.core.event

import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.core.tracing.operation
import com.faire.jobqueue.TestJobPublisher
import com.faire.metrics.ClassNameMetricLabel
import com.faire.metrics.FakeMetricsClient
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import io.opentracing.noop.NoopTracerFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import kotlin.reflect.KClass

private const val SHOULD_PUBLISH = "should-publish"
private const val DO_NOT_PUBLISH = "do-not-publish"

@TagProductArea(ProductArea.EVENTS)
internal class EventPublisherTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            RealEventPublisherModule(),
            TestJobPublisherModule(),
            BaseGsonTypeAdapterModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<ServiceName>().toInstance(ServiceName("test"))
                    install(SingleEventConsumerModule.create<AllRegionsEventConsumer>())
                    install(
                        SingleEventConsumerModule.create<GlobalIntraServiceTestEventConsumer>(
                            serviceName = ServiceName("test"),
                        ),
                    )
                    install(EventPublisherModule.create<TestEvent>())

                    bindSet<EventFilter> {
                        toInstance(TestEventFilter)
                    }

                    install(EventPublisherModule.create<ConfiguredMigratingEvent>())
                    install(EventPublisherModule.create<MisconfiguredMigratingEvent>())

                    newMapBinder<KClass<out MigratingEvent>, MultiSourceEventSourceProvider>().apply {
                        addBinding(ConfiguredMigratingEvent::class).to<FakeEventSourceProvider>()
                    }
                }
            },
        )
        .build()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var eventPublisher: EventPublisher

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var globalIntraServiceTestEventConsumer: GlobalIntraServiceTestEventConsumer

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Test
    fun `publishes single async event`() {
        eventPublisher.publishAsync(TestEvent(SHOULD_PUBLISH))

        assertThat(eventBus.takeEvents<TestEvent>()).hasSize(1)
        assertThat(eventBus.getAsyncCalls()).isEqualTo(1)
    }

    @Test
    fun `does not publish async event`() {
        eventPublisher.publish(TestEvent(SHOULD_PUBLISH))

        assertThat(eventBus.takeEvents<TestEvent>()).hasSize(1)
        assertThat(eventBus.getAsyncCalls()).isEqualTo(0)
    }

    @Test
    fun `publishes batch async events`() {
        eventPublisher.publishBatchAsync(
            events = listOf(TestEvent(SHOULD_PUBLISH)),
            publishedAt = clock.currentDateTime(),
        )

        assertThat(eventBus.takeEvents<TestEvent>()).hasSize(1)
        assertThat(eventBus.getAsyncCalls()).isEqualTo(1)
    }

    @Test
    fun `does not batch async event`() {
        eventPublisher.publishBatch(
            events = listOf(TestEvent(SHOULD_PUBLISH)),
            publishedAt = clock.currentDateTime(),
        )

        assertThat(eventBus.takeEvents<TestEvent>()).hasSize(1)
        assertThat(eventBus.getAsyncCalls()).isEqualTo(0)
    }

    @Test
    fun `publish outside of transaction`() {
        eventPublisher.publish(TestEvent(SHOULD_PUBLISH))
        assertThat(eventBus.takeEvents<TestEvent>()).hasSize(1)
        assertThat(jobPublisher.publishedJobsCount<PublishEventJob>()).isEqualTo(0)
    }

    @Test
    fun `publish in transactional job`() {
        transactor.callPrimary {
            eventPublisher.publish(TestEvent(SHOULD_PUBLISH))
            assertThat(eventBus.takeEvents<TestEvent>()).isEmpty()
        }
        assertThat(jobPublisher.publishedJobsCount<PublishEventJob>()).isEqualTo(1)
        assertThat(eventBus.takeEvents<TestEvent>()).hasSize(1)
    }

    @Test
    fun `publish in postcommit with setting`() {
        configVars.overrideConfigValue(CoreConfigKey.PUBLISH_EVENTS_IN_POST_COMMIT_INSTEAD_OF_JOB, "true")
        transactor.callPrimary { session ->
            // Post commit tasks run in the order added, this asserts it actually happens in a postcommit
            // and not in the transaction.
            session.addPostCommitTask {
                assertThat(eventBus.takeEvents<TestEvent>()).isEmpty()
            }
            eventPublisher.publish(TestEvent(SHOULD_PUBLISH))
            session.addPostCommitTask {
                assertThat(eventBus.takeEvents<TestEvent>()).hasSize(1)
            }
        }
        assertThat(jobPublisher.publishedJobsCount<PublishEventJob>()).isEqualTo(0)
    }

    @Test
    fun `will publish events with context information in EventWrapper`() {
        configVars.overrideConfigValue(CoreConfigKey.AWS_REGION, "test-region")
        clock.advanceMonths(1)

        val testEvent = TestEvent(SHOULD_PUBLISH)
        LoggingMdc.operation(
            tracer = NoopTracerFactory.create(),
            operation = LoggingMdc.OPT_HTTP,
            rootOperationId = "test-rop",
            rootOperationType = "test-ropt",
        ) {
            eventPublisher.publish(testEvent)
        }

        val eventWrapper = eventBus.takeEventWrappers<TestEvent>().single()
        with(eventWrapper) {
            assertThat(event).isEqualTo(testEvent)
            assertThat(published_at).isEqualTo(clock.currentDateTime())
            assertThat(dispatched_at).isEqualTo(clock.currentDateTime())
            assertThat(root_operation_id).isEqualTo("test-rop")
            assertThat(root_operation_type).isEqualTo("test-ropt")
            assertThat(publisher).isEqualTo("test")
            assertThat(publisher_region).isEqualTo("test-region")
            assertThat(publisher_environment).isEqualTo(Env.TEST)
        }
    }

    @Test
    fun `batch publish includes publisher_environment in EventWrapper`() {
        eventPublisher.publishBatch(
            events = listOf(TestEvent(SHOULD_PUBLISH)),
            publishedAt = clock.currentDateTime(),
        )

        val eventWrapper = eventBus.takeEventWrappers<TestEvent>().single()
        assertThat(eventWrapper.publisher_environment).isEqualTo(Env.TEST)
    }

    @Test
    fun `when an event is not filtered out by an event filter, the event is published`() {
        eventPublisher.publish(TestEvent(SHOULD_PUBLISH))
        assertThat(eventBus.takeEvents<TestEvent>()).hasSize(1)
    }

    @Test
    fun `when the event is filtered out by an event filter, the event is not published`() {
        eventPublisher.publish(TestEvent(DO_NOT_PUBLISH))
        assertThat(eventBus.takeEvents<TestEvent>()).isEmpty()
    }

    @Test
    fun `when an event is filtered out by an event filter, it increases a counter metric`() {
        val event = TestEvent(DO_NOT_PUBLISH)
        val metricName = "faire.event.publisher.events_filtered_out"
        val labels = listOf(
            ClassNameMetricLabel("event_filter", TestEventFilter::class),
            ClassNameMetricLabel("event", TestEvent::class),
        )

        eventPublisher.publish(event)
        assertThat(metricsClient.getCounterValueByIdentifier(metricName, labels)).isEqualTo(1.0)

        metricsClient.resetMetrics()

        eventPublisher.publishBatch(events = listOf(event), publishedAt = clock.currentDateTime())
        assertThat(metricsClient.getCounterValueByIdentifier(metricName, labels)).isEqualTo(1.0)
    }

    @Test
    fun `when publishing a MigratingEvent and there's no SoT checker for the event, it publishes the event`() {
        val event = MisconfiguredMigratingEvent()
        eventPublisher.publish(event)
        assertThat(eventBus.takeEvents<MisconfiguredMigratingEvent>()).hasSize(1)

        eventPublisher.publishBatch(events = listOf(event), publishedAt = clock.currentDateTime())
        assertThat(eventBus.takeEvents<MisconfiguredMigratingEvent>()).hasSize(1)
    }

    @Test
    fun `when publishing a MigratingEvent and the service is the SoT of the event, the event is published`() {
        val event = ConfiguredMigratingEvent(isSourceOfTruth = true)
        eventPublisher.publish(event)
        assertThat(eventBus.takeEvents<ConfiguredMigratingEvent>()).hasSize(1)

        eventPublisher.publishBatch(events = listOf(event), publishedAt = clock.currentDateTime())
        assertThat(eventBus.takeEvents<ConfiguredMigratingEvent>()).hasSize(1)
    }

    @Test
    fun `when a MigratingEvent is published, it must contain the emitting service`() {
        val event = ConfiguredMigratingEvent(isSourceOfTruth = true)
        eventPublisher.publish(event)
        val publishedEvents = eventBus.takeEvents<ConfiguredMigratingEvent>()
        assertThat(publishedEvents).hasSize(1)
        assertThat(publishedEvents.first().emittingService).isNotNull()
    }

    @Test
    fun `when publishing a MigratingEvent and the service is not the SoT of the event, the event is not published`() {
        val event = ConfiguredMigratingEvent(isSourceOfTruth = false)
        eventPublisher.publish(event)
        assertThat(eventBus.takeEvents<ConfiguredMigratingEvent>()).isEmpty()

        eventPublisher.publishBatch(events = listOf(event), publishedAt = clock.currentDateTime())
        assertThat(eventBus.takeEvents<ConfiguredMigratingEvent>()).isEmpty()
    }

    @Test
    fun `simulate publish dispatches global intra-service events`() {
        eventBus.simulatePublish(GlobalIntraServiceTestEvent("intra-service-event"))

        assertThat(globalIntraServiceTestEventConsumer.consumedCount).isEqualTo(1)
    }

    private class FakeEventSourceProvider : MultiSourceEventSourceProvider {
        override fun isPublisherPrimary(event: MigratingEvent): Boolean {
            return event is ConfiguredMigratingEvent && event.isSourceOfTruth
        }
    }

    @EventStreamName("configured-migrating-event")
    internal data class ConfiguredMigratingEvent(
        val isSourceOfTruth: Boolean,
        override val emittingService: ServiceName? = null,
    ) : MigratingEvent {
        override fun shardingKey(): String = "shardingKey"
    }

    @EventStreamName("misconfigured-migrating-event-2")
    internal data class MisconfiguredMigratingEvent(
        override val emittingService: ServiceName? = null,
    ) : MigratingEvent {
        override fun shardingKey(): String = "shardingKey"
    }

    @EventStreamName("test-intra-service-events")
    @IntraServiceEvent(IntraServiceEventScope.GLOBAL)
    internal data class GlobalIntraServiceTestEvent(
        val id: String,
    ) : Event {
        override fun shardingKey(): String = id
    }

    @TagProductArea(ProductArea.EVENTS)
    @Singleton
    internal class GlobalIntraServiceTestEventConsumer @Inject constructor() :
        SingleEventConsumer<GlobalIntraServiceTestEvent> {
        var consumedCount: Int = 0

        override fun consume(event: GlobalIntraServiceTestEvent) {
            consumedCount++
        }
    }

    private object TestEventFilter : EventFilter {
        override fun shouldPublish(event: Event): Boolean {
            return (event as? TestEvent)?.id != DO_NOT_PUBLISH
        }
    }
}
