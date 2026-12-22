package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DbEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.UpdateEntityListener
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

private const val ENTITY_NAME = "name"

@TagProductArea(ProductArea.EVENTS)
internal class BatchReplicatedEntityEventConsumerUpdateListenerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            ReplicatedEntityMigratingEventTestModule,
            object : KAbstractModule() {
                override fun configure() {
                    bindSet<UpdateEntityListener> {
                        to<RecordingUpdateEntityListener>()
                    }
                    install(BatchEventConsumerModule.create<NoUpdateAfterSyncingChildEntitiesConsumer>())
                }
            },
        )
        .build()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var updateEntityListener: RecordingUpdateEntityListener

    @Test
    fun `update listeners fire once when an existing entity is updated`() {
        val token = Token.generate<TEST_TYPE>()
        transactor.callPrimary { session ->
            session.save(
                DbTestMigratingPublishableEntity().apply {
                    this.token = token
                    active = true
                    namedEntity.name = ENTITY_NAME
                    country = Country.CAN
                },
            )
        }
        updateEntityListener.reset()

        eventBus.simulatePublish(createEvent(token, version = 2))

        assertThat(findCountry(token)).isEqualTo(Country.USA)
        assertThat(updateEntityListener.updatedTokens).containsExactly(token)
    }

    @Test
    fun `update listeners do not fire when a new entity is created`() {
        val token = Token.generate<TEST_TYPE>()

        eventBus.simulatePublish(createEvent(token, version = 1))

        assertThat(findCountry(token)).isEqualTo(Country.USA)
        assertThat(updateEntityListener.updatedTokens).isEmpty()
    }

    private fun createEvent(token: Token<TEST_TYPE>, version: Long): TestMigratingPublishableEntityEvent {
        return TestMigratingPublishableEntityEvent(
            name = ENTITY_NAME,
            active = true,
            country = Country.USA,
            token = token,
            version = version,
        )
    }

    private fun findCountry(token: Token<TEST_TYPE>): Country {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbTestMigratingPublishableEntityTable) { entities ->
                addEq(entities.token, token)
            }.uniqueResult()!!.country
        }
    }
}

@Singleton
@TagProductArea(ProductArea.EVENTS)
private class NoUpdateAfterSyncingChildEntitiesConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbTestMigratingPublishableEntity,
        TestMigratingPublishableEntityEvent,
        TEST_TYPE,
        >() {
    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false
}

@Singleton
private class RecordingUpdateEntityListener @Inject constructor() : UpdateEntityListener, ResettableFake {
    val updatedTokens = CopyOnWriteArrayList<Token<TEST_TYPE>>()

    override fun beforeUpdate(session: WriteSession, entity: DbEntity) {
        if (entity is DbTestMigratingPublishableEntity) {
            updatedTokens.add(entity.token)
        }
    }

    override fun reset() {
        updatedTokens.clear()
    }
}
