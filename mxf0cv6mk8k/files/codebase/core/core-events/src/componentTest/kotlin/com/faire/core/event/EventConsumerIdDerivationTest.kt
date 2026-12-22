package com.faire.core.event

import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.test.FaireTestRule
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class EventConsumerIdDerivationTest {

    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<Transactor>().toInstance(FakeTransactor)
                }
            },
            TestEventsModule(),
            SingleEventConsumerModule.create<BrandRefreshEventConsumer>(),
            SingleEventConsumerModule.create<BarConsumer>(),
            SingleEventConsumerModule.create<BrandPoller>(),
            SingleEventConsumerModule.create(
                consumerTypeLiteral = object : TypeLiteral<TestGenericReplicationConsumer<DbTestBrand, TestBrandVersionedEvent>>() {},
            ),
            SingleEventConsumerModule.create<CrdbTestBrandReplicationConsumer>(
                consumerId = EventConsumerId.of("test-brand-crdb-repl"),
            ),
            SingleEventConsumerModule.create<ConcreteTestBrandReplicationConsumer>(),
            SingleEventConsumerModule.create<PerPodEventConsumer>(
                eventConsumptionStrategy = EventConsumptionStrategy.PER_POD,
            ),
            SingleEventConsumerModule.create<TooLongConsumerNameForTheThirtyCharLimitEventConsumer>(),
        )
        .build()

    @Inject
    private lateinit var eventConsumerConfigs: EventConsumerConfigs

    @Inject
    @ForPerConsumerQueues
    private lateinit var perConsumerQueueIds: Set<String>

    @Test
    fun `AC1 BrandRefreshEventConsumer auto-derives consumerId as brand-refresh`() {
        val config = eventConsumerConfigs.get(typeLiteral<BrandRefreshEventConsumer>())
        assertThat(config.consumerId).isEqualTo(EventConsumerId.of("brand-refresh"))
    }

    @Test
    fun `Consumer suffix is stripped when deriving consumerId`() {
        val config = eventConsumerConfigs.get(typeLiteral<BarConsumer>())
        assertThat(config.consumerId).isEqualTo(EventConsumerId.of("bar"))
    }

    @Test
    fun `class name without recognized suffix is kebab-cased as consumerId`() {
        val config = eventConsumerConfigs.get(typeLiteral<BrandPoller>())
        assertThat(config.consumerId).isEqualTo(EventConsumerId.of("brand-poller"))
    }

    @Test
    fun `AC2 generic replication consumer derives consumerId from entity type parameter not class name`() {
        val config = eventConsumerConfigs.get(
            object : TypeLiteral<TestGenericReplicationConsumer<DbTestBrand, TestBrandVersionedEvent>>() {},
        )
        assertThat(config.consumerId).isEqualTo(EventConsumerId.of("test-brand-repl"))
        assertThat(config.consumerId).isNotEqualTo(EventConsumerId.of("test-generic-replication"))
    }

    @Test
    fun `AC2b concrete replication consumer derives consumerId from entity type not class name`() {
        val config = eventConsumerConfigs.get(typeLiteral<ConcreteTestBrandReplicationConsumer>())
        // Entity-type derivation: DbAltBrand → "alt-brand-repl"
        // Class-name derivation would give null ("concrete-test-brand-replication" is 31 chars, exceeds MAX_LENGTH=30)
        assertThat(config.consumerId).isEqualTo(EventConsumerId.of("alt-brand-repl"))
    }

    @Test
    fun `AC3 PER_POD consumer does not contribute to per-consumer queue spec`() {
        assertThat(perConsumerQueueIds).doesNotContain("per-pod")
    }

    @Test
    fun `PER_SERVICE consumers contribute to per-consumer queue spec`() {
        assertThat(perConsumerQueueIds).contains("brand-refresh", "bar", "brand-poller")
    }

    @Test
    fun `explicit consumerId override lets two replication consumers share an entity type without queue collision`() {
        val primaryConfig = eventConsumerConfigs.get(
            object : TypeLiteral<TestGenericReplicationConsumer<DbTestBrand, TestBrandVersionedEvent>>() {},
        )
        val crdbConfig = eventConsumerConfigs.get(typeLiteral<CrdbTestBrandReplicationConsumer>())

        assertThat(primaryConfig.consumerId).isEqualTo(EventConsumerId.of("test-brand-repl"))
        assertThat(crdbConfig.consumerId).isEqualTo(EventConsumerId.of("test-brand-crdb-repl"))
        assertThat(perConsumerQueueIds).contains("test-brand-repl", "test-brand-crdb-repl")
    }

    @Test
    fun `consumer whose derived ID exceeds MAX_LENGTH has null consumerId`() {
        val config = eventConsumerConfigs.get(
            typeLiteral<TooLongConsumerNameForTheThirtyCharLimitEventConsumer>(),
        )
        assertThat(config.consumerId).isNull()
    }

    @Test
    fun `consumer whose derived ID exceeds MAX_LENGTH is excluded from per-consumer queue spec`() {
        assertThat(perConsumerQueueIds).doesNotContain("too-long-consumer-name-for-the-thirty-char-limit")
    }

    @EventStreamName("consumer-id-test-brand")
    private data class TestBrandVersionedEvent(val id: String, override val version: Long = 0) :
        Event, VersionedEntityEvent {
        override fun shardingKey(): String = id
    }

    private class DbTestBrand : DbReplicatedEntity<TestBrandVersionedEvent> {
        override lateinit var id: Id<DbTestBrand>
        override var sourceVersion: Long = 0
        override fun initialize(session: WriteSession, event: TestBrandVersionedEvent) = Unit
        override fun sync(event: TestBrandVersionedEvent) = Unit
    }

    // Separate entity type for the concrete consumer test to avoid clashing with DbTestBrand's
    // derived ID ("test-brand-repl") used by TestGenericReplicationConsumer.
    private class DbAltBrand : DbReplicatedEntity<TestBrandVersionedEvent> {
        override lateinit var id: Id<DbAltBrand>
        override var sourceVersion: Long = 0
        override fun initialize(session: WriteSession, event: TestBrandVersionedEvent) = Unit
        override fun sync(event: TestBrandVersionedEvent) = Unit
    }

    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class BrandRefreshEventConsumer @Inject constructor() : SingleEventConsumer<TestBrandVersionedEvent> {
        override fun consume(event: TestBrandVersionedEvent) = Unit
    }

    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class BarConsumer @Inject constructor() : SingleEventConsumer<TestBrandVersionedEvent> {
        override fun consume(event: TestBrandVersionedEvent) = Unit
    }

    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class BrandPoller @Inject constructor() : SingleEventConsumer<TestBrandVersionedEvent> {
        override fun consume(event: TestBrandVersionedEvent) = Unit
    }

    @TagProductArea(ProductArea.TEST)
    private class TestGenericReplicationConsumer<T : DbReplicatedEntity<E>, E> :
        SingleEventConsumer<E>,
        ReplicatedEntityEventConsumerContracts<T, E>
        where E : VersionedEntityEvent, E : Event {
        override fun consume(event: E) = Unit
    }

    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class CrdbTestBrandReplicationConsumer @Inject constructor() :
        SingleEventConsumer<TestBrandVersionedEvent>,
        ReplicatedEntityEventConsumerContracts<DbTestBrand, TestBrandVersionedEvent> {
        override fun consume(event: TestBrandVersionedEvent) = Unit
    }

    // Concrete (non-generic) replication consumer — used to verify that entity-type derivation
    // works for classes that directly bind type parameters rather than declaring them as open.
    // Uses DbAltBrand (→ "alt-brand-repl") to avoid conflicting with DbTestBrand
    // (→ "test-brand-repl") already used by TestGenericReplicationConsumer.
    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class ConcreteTestBrandReplicationConsumer @Inject constructor() :
        SingleEventConsumer<TestBrandVersionedEvent>,
        ReplicatedEntityEventConsumerContracts<DbAltBrand, TestBrandVersionedEvent> {
        override fun consume(event: TestBrandVersionedEvent) = Unit
    }

    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class PerPodEventConsumer @Inject constructor() : SingleEventConsumer<TestBrandVersionedEvent> {
        override fun consume(event: TestBrandVersionedEvent) = Unit
    }

    // Derived ID would be "too-long-consumer-name-for-the-thirty-char-limit" (48 chars > MAX_LENGTH=30)
    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class TooLongConsumerNameForTheThirtyCharLimitEventConsumer @Inject constructor() :
        SingleEventConsumer<TestBrandVersionedEvent> {
        override fun consume(event: TestBrandVersionedEvent) = Unit
    }
}
