package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.FairePersistenceTestRule
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class ServiceEventFixtureCerGerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            ServiceEventFixtureModule,
            TestEventsModule(),
            TestAudienceProfileDynamoModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<SessionDataProvider>()
                        .toInstance(object : SessionDataProvider {
                            override fun get(): SessionData? = null
                            override fun getOrThrow(): Nothing = error("No session")
                        })
                }
            },
        )
        .build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    private val CER_GER by eventIdentifier<Token<TEST_TYPE>, FixtureCerGerEvent>()
    private val PLAIN by eventIdentifier<Token<TEST_TYPE>, FixturePlainEvent>()

    @Test
    fun `createEvent defaults performCerReplication to true`() {
        val token = Token.generate<TEST_TYPE>()

        serviceEventFixture.createEvent(CER_GER, token) {
            FixtureCerGerEvent(token = token, version = 1)
        }

        with(eventBus.takeEvents<FixtureCerGerEvent>().single()) {
            assertThat(performCerReplication).isTrue()
            assertThat(version).isEqualTo(1)
        }
    }

    @Test
    fun `createEvent honors performCerReplication false`() {
        val token = Token.generate<TEST_TYPE>()

        serviceEventFixture.createEvent(CER_GER, token, performCerReplication = false) {
            FixtureCerGerEvent(token = token, version = 1)
        }

        assertThat(eventBus.takeEvents<FixtureCerGerEvent>().single().performCerReplication).isFalse()
    }

    @Test
    fun `createEvent accepts positional eventProvider`() {
        val token = Token.generate<TEST_TYPE>()
        val eventProvider = { FixtureCerGerEvent(token = token, version = 1) }

        serviceEventFixture.createEvent(CER_GER, token, eventProvider)

        assertThat(eventBus.takeEvents<FixtureCerGerEvent>().single().performCerReplication).isTrue()
    }

    @Test
    fun `createEvents defaults performCerReplication to true`() {
        val token = Token.generate<TEST_TYPE>()

        serviceEventFixture.createEvents(
            id = CER_GER,
            defaultEvent = FixtureCerGerEvent(token = Token.generate(), version = 0),
            keyExtractor = { this.token },
            eventProviders = listOf { it.copy(token = token, version = 1) },
        )

        assertThat(eventBus.takeEvents<FixtureCerGerEvent>().single().performCerReplication).isTrue()
    }

    @Test
    fun `createEvents honors performCerReplication false`() {
        val token = Token.generate<TEST_TYPE>()

        serviceEventFixture.createEvents(
            id = CER_GER,
            defaultEvent = FixtureCerGerEvent(token = Token.generate(), version = 0),
            keyExtractor = { this.token },
            performCerReplication = false,
            eventProviders = listOf { it.copy(token = token, version = 1) },
        )

        assertThat(eventBus.takeEvents<FixtureCerGerEvent>().single().performCerReplication).isFalse()
    }

    @Test
    fun `updateEvent defaults performCerReplication to true after version bump`() {
        val token = Token.generate<TEST_TYPE>()
        serviceEventFixture.createEvent(CER_GER, token, performCerReplication = false) {
            FixtureCerGerEvent(token = token, version = 1)
        }
        eventBus.takeEvents<FixtureCerGerEvent>()

        serviceEventFixture.updateEvent(CER_GER, token) { event -> event }

        with(eventBus.takeEvents<FixtureCerGerEvent>().single()) {
            assertThat(performCerReplication).isTrue()
            assertThat(version).isEqualTo(2)
        }
    }

    @Test
    fun `updateEvent modifier can set performCerReplication false`() {
        val token = Token.generate<TEST_TYPE>()
        serviceEventFixture.createEvent(CER_GER, token) {
            FixtureCerGerEvent(token = token, version = 1)
        }
        eventBus.takeEvents<FixtureCerGerEvent>()

        serviceEventFixture.updateEvent(CER_GER, token) { event ->
            event.copy(performCerReplication = false)
        }

        with(eventBus.takeEvents<FixtureCerGerEvent>().single()) {
            assertThat(performCerReplication).isFalse()
            assertThat(version).isEqualTo(2)
        }
    }

    @Test
    fun `updateEvents defaults performCerReplication to true after version bump`() {
        val token = Token.generate<TEST_TYPE>()
        serviceEventFixture.createEvent(CER_GER, token, performCerReplication = false) {
            FixtureCerGerEvent(token = token, version = 1)
        }
        eventBus.takeEvents<FixtureCerGerEvent>()

        serviceEventFixture.updateEvents(CER_GER, mapOf(token to { event -> event }))

        with(eventBus.takeEvents<FixtureCerGerEvent>().single()) {
            assertThat(performCerReplication).isTrue()
            assertThat(version).isEqualTo(2)
        }
    }

    @Test
    fun `updateEvents modifier can set performCerReplication false`() {
        val token = Token.generate<TEST_TYPE>()
        serviceEventFixture.createEvent(CER_GER, token) {
            FixtureCerGerEvent(token = token, version = 1)
        }
        eventBus.takeEvents<FixtureCerGerEvent>()

        serviceEventFixture.updateEvents(
            CER_GER,
            mapOf(token to { event -> event.copy(performCerReplication = false) }),
        )

        with(eventBus.takeEvents<FixtureCerGerEvent>().single()) {
            assertThat(performCerReplication).isFalse()
            assertThat(version).isEqualTo(2)
        }
    }

    @Test
    fun `createEvent leaves non GerCer events unchanged`() {
        val token = Token.generate<TEST_TYPE>()

        val published = serviceEventFixture.createEvent(PLAIN, token) {
            FixturePlainEvent(token = token)
        }

        assertThat(eventBus.takeEvents<FixturePlainEvent>().single()).isEqualTo(published)
    }
}

@EventStreamName("service-event-fixture-cer-ger-test")
internal data class FixtureCerGerEvent(
    val token: Token<TEST_TYPE>,
    override val version: Long,
    override var performCerReplication: Boolean? = false,
) : GerCerVersionedEntityEvent {
    override fun shardingKey(): String = token.id
}

@EventStreamName("service-event-fixture-plain-event-test")
internal data class FixturePlainEvent(
    val token: Token<TEST_TYPE>,
) : Event {
    override fun shardingKey(): String = token.id
}
