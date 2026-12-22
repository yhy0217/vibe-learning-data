package com.faire.core.event

import com.faire.address.Country
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.DbTestEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.TestMySqlModule
import com.faire.persistence.Transactor
import com.faire.persistence.bindDbEntity
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val BACKFILL_NAME = "com.faire.test.FooBackfill"
private const val ROOT_WORKLOAD_WRITE_ROWS_METRIC = "faire.root_workload.write_footprint.rows"
private val ENTITY_TOKEN = "ttt_root_workload".toToken<TEST_TYPE>()

@TagProductArea(ProductArea.EVENTS)
internal class EventConsumerRouterRootWorkloadTest {
    @get:Rule
    var rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutMysqlModule()
        .extraModules(
            TestMySqlModule(serviceName = "backend", installWriteModeModule = true),
            TestEventsModule(),
            RealEventPublisherModule(),
            DefaultSettingsModule(),
            TestJobPublisherModule(),
            BaseGsonTypeAdapterModule(),
            NoopStringTranslatorModule,
            SingleEventConsumerModule.create<TestWritingEventConsumer>(),
            object : KAbstractModule() {
                override fun configure() {
                    binder().bindDbEntity<DbTestPublishableEntity>()
                    install(PublishableEntityModule<DbTestPublishableEntity>())

                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()

                    bindSet<EventFilter> { }
                }
            },
        )
        .build()

    @Inject
    private lateinit var eventConsumerRouter: EventConsumerRouter

    @Inject
    private lateinit var writingEventConsumer: TestWritingEventConsumer

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `writes made by consumers of sideloaded backfill events are attributed downstream to the backfill`() {
        writingEventConsumer.codeToRun = {
            transactor.callPrimary { session -> session.save(DbTestEntity().apply { name = "foo" }) }
        }
        val wrapper = EventWrapper(
            event = TestPublishableEntityEvent(
                name = "foo",
                active = true,
                country = Country.CAN,
                token = ENTITY_TOKEN,
            ),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = "$BACKFILL_NAME::1",
            root_operation_type = LoggingMdc.OPT_BACKFILL,
            publisher = "backend-worker",
            publisher_region = "us-east-1",
        )
        RecordedMetrics.clear()

        eventConsumerRouter.sendToConsumers(
            PostEventsRequest(
                eventStreamName = "test-publishable-entities",
                events = listOf(gson.toJson(wrapper)),
            ),
        )

        assertThat(writingEventConsumer.consumes).isEqualTo(1)
        val recordedLabels = RecordedMetrics[ROOT_WORKLOAD_WRITE_ROWS_METRIC].orEmpty().keys.map { attributes ->
            attributes.mapKeys { it.key.key }.mapValues { it.value.toString().lowercase() }
        }
        assertThat(recordedLabels).anySatisfy { labels ->
            assertThat(labels).containsAllEntriesOf(
                mapOf(
                    "root_type" to "backfill",
                    "workload" to BACKFILL_NAME.lowercase(),
                    "statement_type" to "insert",
                    "source" to "downstream",
                ),
            )
        }
    }
}

@Singleton
@TagProductArea(ProductArea.TEST)
internal class TestWritingEventConsumer @Inject constructor() : TestEventConsumer<TestPublishableEntityEvent>()
