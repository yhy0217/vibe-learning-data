package com.faire.core.event

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createWetRun
import com.faire.address.Country
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.TestMySqlModule
import com.faire.persistence.Transactor
import com.faire.persistence.bindDbEntity
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Covers the branch of [EventBackfillDirectEventPublisher] where backend targets itself: events
 * must be delivered in-process via [EventConsumerRouter] rather than the self-referential HTTP call
 * (which is broken; see FD-282724).
 */
@TagProductArea(ProductArea.EVENTS)
internal class EventBackfillDirectEventPublisherSelfTargetTest {
    @get:Rule
    var rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutMysqlModule()
        .extraModules(
            TestMySqlModule(serviceName = "backend", installWriteModeModule = true),
            TestEventsModule(),
            RealEventPublisherModule(),
            DefaultSettingsModule(),
            TestJobPublisherModule(),
            FakeFaireBackfilaModule,
            BaseGsonTypeAdapterModule(),
            NoopStringTranslatorModule,
            TestPublishableEntityBackfillModule,
            SingleEventConsumerModule.create<TestSelfTargetEventConsumer>(),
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
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var eventProcessingServiceApi: FakeEventProcessingServiceApi

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var selfTargetEventConsumer: TestSelfTargetEventConsumer

    @Test
    @RunJobs
    fun `delivers events in-process instead of calling itself over HTTP`() {
        val token = "ttt_123".toToken<TEST_TYPE>()
        val id = transactor.callPrimary { session ->
            val entity = DbTestPublishableEntity()
            entity.namedEntity.name = "foo"
            entity.active = true
            entity.country = Country.CAN
            entity.token = token
            session.save(entity)
            entity.id
        }
        assertThat(id).isNotNull()

        // Creating the entity already auto-publishes an event; clear it so only the backfill's
        // republish is captured below (mirrors PublishableEntityBackfillTest's createEntity helper).
        selfTargetEventConsumer.clear()

        val parameters = PublishableEntityBackfillParameters(
            entityClass = DbTestPublishableEntity::class.qualifiedName!!,
            entityFilter = "token=${token.id}",
            targetServiceName = "backend",
        )
        val run = backfila.createWetRun<PublishableEntityBackfill>(parameters = parameters)
        run.batchSize = 100
        run.execute()

        assertThat(selfTargetEventConsumer.consumedSingleEvents)
            .extracting<String> { it.name }
            .containsExactly("foo")
        assertThat(eventProcessingServiceApi.events).isEmpty()
    }
}

@Singleton
@TagProductArea(ProductArea.TEST)
internal class TestSelfTargetEventConsumer @Inject constructor() : TestEventConsumer<TestPublishableEntityEvent>()
