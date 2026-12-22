package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class BatchReplicatedEntityMigratingEventConsumerTest {

    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            ReplicatedEntityMigratingEventTestModule,
            object : KAbstractModule() {
                override fun configure() {
                    install(
                        BatchEventConsumerModule.create<
                            BatchReplicatedExposedEntityEventConsumer<
                                DbTestMigratingPublishableEntity,
                                TestMigratingPublishableEntityEvent,
                                TEST_TYPE,
                                >,
                            >(),
                    )
                }
            },
        )
        .build()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    private val dbTestMigratingPublishableEntity: DbTestMigratingPublishableEntity = DbTestMigratingPublishableEntity()

    @Before
    fun setUp() {
        dbTestMigratingPublishableEntity.active = true
        dbTestMigratingPublishableEntity.namedEntity.name = "foo"
        dbTestMigratingPublishableEntity.country = Country.CAN
        dbTestMigratingPublishableEntity.token = Token.generate()
    }

    @Test
    fun `events emitted by this service are not handled by itself`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestMigratingPublishableEntity).id
        }
        // send event
        val testEventSourceOfTruth = TestMigratingPublishableEntityEvent(
            active = true,
            name = "primary",
            country = Country.USA, // event has a different country
            token = dbTestMigratingPublishableEntity.token,
            version = 2,
            // because the service name matches the current service, we'll ignore this event.
            emittingService = ServiceName("test"),
        )
        eventBus.simulatePublish(testEventSourceOfTruth)

        // but the country should not be updated since the event is ignored because we're source of truth
        transactor.callPrimary { session ->
            val dbEntity = session.load(id)
            with(dbEntity) {
                assertThat(country).isEqualTo(Country.CAN)
            }
        }

        val testEventNotSource = TestMigratingPublishableEntityEvent(
            active = true,
            name = "non-primary",
            country = Country.USA, // event has a different country
            token = dbTestMigratingPublishableEntity.token,
            version = 2,
            // Event is emitted by a different service, so we'll process it.
            emittingService = ServiceName("other-service"),
        )
        eventBus.simulatePublish(testEventNotSource)

        // because we're considered non-source of truth, we should process the event and update the country
        transactor.callPrimary { session ->
            val dbEntity = session.load(id)
            with(dbEntity) {
                assertThat(country).isEqualTo(Country.USA)
            }
        }
    }
}
