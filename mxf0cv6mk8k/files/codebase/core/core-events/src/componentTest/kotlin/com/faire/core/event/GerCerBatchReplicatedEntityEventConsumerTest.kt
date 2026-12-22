package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.ServiceMigrationConfiguration.RolloutPhase
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class GerCerBatchReplicatedEntityEventConsumerTest {

    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            ReplicatedEntityMigratingEventTestModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<GerCerSideEffectRecorder>().toInstance(GerCerSideEffectRecorder())
                    install(BatchEventConsumerModule.create<TestGerCerMigratingPublishableEntityEventConsumer>())
                }
            },
        )
        .build()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var sideEffectRecorder: GerCerSideEffectRecorder

    @Inject
    private lateinit var rolloutPhase: GerCerConsumerTestRolloutPhase

    private val dbTestMigratingPublishableEntity: DbTestMigratingPublishableEntity = DbTestMigratingPublishableEntity()

    @Before
    fun setUp() {
        sideEffectRecorder.reset()
        dbTestMigratingPublishableEntity.active = true
        dbTestMigratingPublishableEntity.namedEntity.name = "foo"
        dbTestMigratingPublishableEntity.country = Country.CAN
        dbTestMigratingPublishableEntity.token = Token.generate()
    }

    @Test
    fun `perform cer replication true updates entity and runs side effects`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestMigratingPublishableEntity).id
        }
        sideEffectRecorder.reset()

        eventBus.simulatePublish(
            TestMigratingPublishableEntityEvent(
                active = true,
                name = "replicated",
                country = Country.USA,
                token = dbTestMigratingPublishableEntity.token,
                version = 2,
                performCerReplication = true,
            ),
        )

        transactor.callPrimary { session ->
            val dbEntity = session.load(id)
            assertThat(dbEntity.country).isEqualTo(Country.USA)
        }
        assertThat(sideEffectRecorder.invocationCount).isEqualTo(1)
        assertThat(sideEffectRecorder.lastEventCount).isEqualTo(1)
    }

    @Test
    fun `perform cer replication false skips entity update but still runs side effects`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestMigratingPublishableEntity).id
        }
        sideEffectRecorder.reset()

        eventBus.simulatePublish(
            TestMigratingPublishableEntityEvent(
                active = true,
                name = "side-effect-only",
                country = Country.USA,
                token = dbTestMigratingPublishableEntity.token,
                version = 2,
                performCerReplication = false,
            ),
        )

        transactor.callPrimary { session ->
            val dbEntity = session.load(id)
            assertThat(dbEntity.country).isEqualTo(Country.CAN)
        }
        assertThat(sideEffectRecorder.invocationCount).isEqualTo(1)
        assertThat(sideEffectRecorder.lastEventCount).isEqualTo(1)
    }

    @Test
    fun `missing perform cer replication updates entity in clean up phase`() {
        rolloutPhase.value = RolloutPhase.CLEAN_UP

        assertThat(countryAfterPublishing(performCerReplication = null)).isEqualTo(Country.USA)
        assertThat(sideEffectRecorder.invocationCount).isEqualTo(1)
    }

    @Test
    fun `missing perform cer replication skips entity update before clean up phase`() {
        rolloutPhase.value = RolloutPhase.GRADUAL_ROLLOUT

        assertThat(countryAfterPublishing(performCerReplication = null)).isEqualTo(Country.CAN)
        assertThat(sideEffectRecorder.invocationCount).isEqualTo(1)
    }

    @Test
    fun `missing perform cer replication updates entity without a rollout phase`() {
        assertThat(countryAfterPublishing(performCerReplication = null)).isEqualTo(Country.USA)
        assertThat(sideEffectRecorder.invocationCount).isEqualTo(1)
    }

    @Test
    fun `perform cer replication false skips entity update in clean up phase`() {
        rolloutPhase.value = RolloutPhase.CLEAN_UP

        assertThat(countryAfterPublishing(performCerReplication = false)).isEqualTo(Country.CAN)
        assertThat(sideEffectRecorder.invocationCount).isEqualTo(1)
    }

    @Test
    fun `older cer event hidden behind newer ger winner is skipped and side effects run on winner`() {
        val id = transactor.callPrimary { session ->
            dbTestMigratingPublishableEntity.version = 3
            session.save(dbTestMigratingPublishableEntity).id
        }
        sideEffectRecorder.reset()

        val olderCerEvent = TestMigratingPublishableEntityEvent(
            active = true,
            name = "older-cer",
            country = Country.GBR,
            token = dbTestMigratingPublishableEntity.token,
            version = 2,
            performCerReplication = true,
        )
        val newerGerEvent = TestMigratingPublishableEntityEvent(
            active = true,
            name = "newer-ger",
            country = Country.USA,
            token = dbTestMigratingPublishableEntity.token,
            version = 3,
            performCerReplication = false,
        )

        eventBus.simulatePublishBatch(listOf(olderCerEvent, newerGerEvent))

        transactor.callPrimary { session ->
            val dbEntity = session.load(id)
            assertThat(dbEntity.country).isEqualTo(Country.CAN)
            assertThat(dbEntity.version).isEqualTo(3)
        }
        assertThat(sideEffectRecorder.invocationCount).isEqualTo(1)
        assertThat(sideEffectRecorder.lastEvents).containsExactly(newerGerEvent)
    }

    private fun countryAfterPublishing(performCerReplication: Boolean?): Country {
        val id = transactor.callPrimary { session ->
            session.save(dbTestMigratingPublishableEntity).id
        }
        sideEffectRecorder.reset()

        eventBus.simulatePublish(
            TestMigratingPublishableEntityEvent(
                active = true,
                name = "replicated",
                country = Country.USA,
                token = dbTestMigratingPublishableEntity.token,
                version = 2,
                performCerReplication = performCerReplication,
            ),
        )

        return transactor.callPrimary { session -> session.load(id).country }
    }
}
