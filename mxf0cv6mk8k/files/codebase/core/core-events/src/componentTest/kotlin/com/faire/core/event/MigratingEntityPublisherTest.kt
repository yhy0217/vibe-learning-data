package com.faire.core.event

import com.faire.address.Country
import com.faire.api.isIllegalStateException
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ServiceName
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.bindDbEntity
import com.faire.persistence.load
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class MigratingEntityPublisherTest {

    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            RealEventPublisherModule(),
            TestJobPublisherModule(),
            DefaultSettingsModule(),
            NoopStringTranslatorModule,
            BaseGsonTypeAdapterModule(),
            TestTracerModule,
            PublishableEntitiesModule,
            object : KAbstractModule() {
                override fun configure() {
                    binder().bindDbEntity<DbTestInvalidPublishableEntity>()
                    binder().bindDbEntity<DbTestMigratingPublishableEntity>()
                    binder().bindDbEntity<DbTestReplicatedEntity>()
                    binder().bindDbEntity<DbTestImage>()
                    install(PublishableEntityModule<DbTestInvalidPublishableEntity>())
                    install(PublishableEntityModule<DbTestMigratingPublishableEntity>())

                    install(
                        SingleEventConsumerModule.create<
                            ExposedReplicatedEntityEventConsumer<
                                DbTestMigratingPublishableEntity,
                                TestMigratingPublishableEntityEvent,
                                >,
                            >(productArea = ProductArea.TEST),
                    )
                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `prohibit PublishableEntity from inheriting directly from DbReplicatedEntity`() {
        assertThatThrownBy {
            transactor.callPrimary { session ->
                val entity = DbTestInvalidPublishableEntity()
                entity.token = "t_123".toToken()
                entity.country = Country.CAN
                session.save(entity)
            }
        }.isIllegalStateException().hasMessageContaining("must not inherit directly from DbReplicatedEntity")
    }

    @RunJobs
    @Test
    fun `skip publishing DbMigratingReplicatedEntity iff change is due to replication`() {
        // publish when wasReplicated is false
        val token = "t_123"
        val id = transactor.callPrimary { session ->
            val entity = DbTestMigratingPublishableEntity()
            entity.namedEntity.name = "primary"
            entity.token = token.toToken()
            entity.country = Country.CAN
            session.save(entity).id
        }

        val testPublishableEntityEvent = TestMigratingPublishableEntityEvent(
            name = "primary",
            active = true,
            token = token.toToken(),
            country = Country.CAN,
            version = 0,
            emittingService = ServiceName("test"),
        )

        assertThat(eventBus.takeEvents<TestMigratingPublishableEntityEvent>().single())
            .isEqualTo(testPublishableEntityEvent)

        val replicationEvent = TestMigratingPublishableEntityEvent(
            name = "non-primary",
            active = false,
            token = token.toToken(),
            country = Country.CAN,
            // use a much larger source version so we can be sure that the update is from the replication
            version = 100,
            emittingService = ServiceName("other-service"),
        )
        eventBus.simulatePublish(replicationEvent)

        // Verify that we did actually apply the update in the replication event.
        transactor.callPrimary { session ->
            val dbEntity = session.load(id)
            with(dbEntity) {
                assertThat(namedEntity.name).isEqualTo("non-primary")
                assertThat(active).isFalse()
                assertThat(sourceVersion).isEqualTo(100)
            }
        }

        // The only event should be the replication event that we enqueued above. We should not have emitted a new event
        // for the update to the replicated entity.
        assertThat(eventBus.takeEvents<TestMigratingPublishableEntityEvent>().single())
            .isEqualTo(replicationEvent)
    }
}
