package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.isAccessible

@TagProductArea(ProductArea.EVENTS)
@DisableInjectorCache
internal class CrdbBatchReplicatedExposedEntityEventConsumerTest {
    private val mySqlTransactor: Transactor = FakeTransactor
    private val crdbTransactor: Transactor = object : Transactor by FakeTransactor {}

    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<Transactor>().toInstance(mySqlTransactor)
                    bind<Transactor>().annotatedWith<CrdbReadWrite>().toInstance(crdbTransactor)
                    bind<ServiceName>().toInstance(ServiceName("test"))
                    bind<ReplicatedEntityWriteEnforcer>().to<FakeReplicatedEntityWriteEnforcer>()
                    install(
                        CrdbBatchReplicatedExposedEntityEventConsumerModule.create<
                            DbCrdbReplTestEntity,
                            CrdbReplTestEvent,
                            TEST_TYPE,
                            >(),
                    )
                    install(
                        CrdbBatchReplicatedExposedEntityEventConsumerModule.create<
                            DbAltCrdbReplTestEntity,
                            CrdbReplTestEvent,
                            TEST_TYPE,
                            >(
                            consumerId = EventConsumerId.of("alt-crdb-repl"),
                        ),
                    )
                }
            },
        )
        .build()

    @Inject
    private lateinit var consumer:
        CrdbBatchReplicatedExposedEntityEventConsumer<DbCrdbReplTestEntity, CrdbReplTestEvent, TEST_TYPE>

    @Inject
    private lateinit var eventConsumerConfigs: EventConsumerConfigs

    @Test
    fun `consumer uses CrdbReadWrite transactor instead of unqualified Transactor`() {
        val injectedTransactor = consumer.injectedTransactor()
        assertThat(injectedTransactor).isSameAs(crdbTransactor)
        assertThat(injectedTransactor).isNotSameAs(mySqlTransactor)
    }

    @Test
    fun `inline generic bindings preserve consumerId derivation and override`() {
        val derivedConfig = eventConsumerConfigs.get(
            object : TypeLiteral<
                CrdbBatchReplicatedExposedEntityEventConsumer<
                    DbCrdbReplTestEntity,
                    CrdbReplTestEvent,
                    TEST_TYPE,
                    >,
                >() {},
        )
        assertThat(derivedConfig.consumerId).isEqualTo(EventConsumerId.of("crdb-repl-test-entity-repl"))

        val overriddenConfig = eventConsumerConfigs.get(
            object : TypeLiteral<
                CrdbBatchReplicatedExposedEntityEventConsumer<
                    DbAltCrdbReplTestEntity,
                    CrdbReplTestEvent,
                    TEST_TYPE,
                    >,
                >() {},
        )
        assertThat(overriddenConfig.consumerId).isEqualTo(EventConsumerId.of("alt-crdb-repl"))
    }

    private fun BatchReplicatedEntityEventConsumer<*, *, *>.injectedTransactor(): Transactor {
        val property = BatchReplicatedEntityEventConsumer::class.memberProperties
            .single { it.name == "transactor" }
        property.isAccessible = true
        return property.get(this) as Transactor
    }

    @EventStreamName("crdb-batch-repl-test")
    internal data class CrdbReplTestEvent(
        override val token: Token<TEST_TYPE>,
        override val version: Long,
        override val emittingService: ServiceName? = null,
    ) : Event, VersionedEntityEvent, ExposedEntityEvent<TEST_TYPE>, MigratingEvent {
        override fun shardingKey(): String = token.id
    }

    internal class DbCrdbReplTestEntity : DbReplicatedEntity<CrdbReplTestEvent>, DbExposedEntity<TEST_TYPE> {
        override lateinit var id: Id<DbCrdbReplTestEntity>
        override lateinit var token: Token<TEST_TYPE>
        override var sourceVersion: Long = 0

        override fun initialize(session: WriteSession, event: CrdbReplTestEvent) {
            token = event.token
        }

        override fun sync(event: CrdbReplTestEvent) = Unit
    }

    internal class DbAltCrdbReplTestEntity : DbReplicatedEntity<CrdbReplTestEvent>, DbExposedEntity<TEST_TYPE> {
        override lateinit var id: Id<DbAltCrdbReplTestEntity>
        override lateinit var token: Token<TEST_TYPE>
        override var sourceVersion: Long = 0

        override fun initialize(session: WriteSession, event: CrdbReplTestEvent) {
            token = event.token
        }

        override fun sync(event: CrdbReplTestEvent) = Unit
    }
}
