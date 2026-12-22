package com.faire.core.event

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.api.BadRequestException
import com.faire.api.isBadRequest
import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.DbTestEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.bindDbEntity
import com.faire.settings.DefaultSettingsModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.util.concurrent.TimeUnit

private const val WRONG_SOT_NAME = "wrong-source-of-truth"

private const val TARGET_SERVICE_NAME = "crm"

@RunWith(Parameterized::class)
@TagProductArea(ProductArea.EVENTS)
@DisableInjectorCache
internal class PublishableEntityBackfillTest(private val useExposedEntity: Boolean) {
    @get:Rule
    var rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            RealEventPublisherModule(),
            DefaultSettingsModule(),
            TestJobPublisherModule(),
            FakeFaireBackfilaModule,
            BaseGsonTypeAdapterModule(),
            NoopStringTranslatorModule,
            TestPublishableEntityBackfillModule,
            object : KAbstractModule() {
                override fun configure() {
                    binder().bindDbEntity<DbTestPublishableEntity>()
                    install(PublishableEntityModule<DbTestPublishableEntity>())

                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()

                    bindSet<EventFilter> {
                        to<TestEventFilter>()
                    }
                }
            },
        )
        .build()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var exposedBackfill: ExposedPublishableEntityBackfill

    @Inject
    private lateinit var idBackfill: PublishableEntityBackfill

    @Inject
    private lateinit var eventBackfillClient: FakeEventBackfillClient

    @Inject
    private lateinit var eventProcessingServiceApi: FakeEventProcessingServiceApi

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs
    fun `publishes events`() {
        createEntity(name = "foo")

        runBackfill()

        val entityEvent = eventBus.takeEvents<TestPublishableEntityEvent>().single()
        assertThat(entityEvent.name).isEqualTo("foo")
        assertThat(entityEvent.emittingService).isEqualTo(ServiceName("test"))
    }

    @Test
    @RunJobs
    fun `publishes events with ALL_SERVICES_UNSAFE`() {
        createEntity(name = "foo")

        runBackfill(serviceName = ALL_SERVICES_UNSAFE)

        val entityEvent = eventBus.takeEvents<TestPublishableEntityEvent>().single()
        assertThat(entityEvent.name).isEqualTo("foo")
        assertThat(entityEvent.emittingService).isEqualTo(ServiceName("test"))
    }

    @Test
    fun `throws if targetServiceName is blank`() {
        createEntity(name = "foo")

        assertThatThrownBy { runBackfill(serviceName = "") }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage("targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services.")

        assertThatThrownBy { runBackfill(serviceName = "   ") }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage("targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services.")
    }

    @Test
    fun `throws if dry run is used`() {
        val expectedMessage = if (useExposedEntity) {
            "Dry-run is not supported for ExposedPublishableEntityBackfill. Run in wet-run mode with a small batch " +
                "size to verify behavior before running at scale."
        } else {
            "Dry-run is not supported for PublishableEntityBackfill. Run in wet-run mode with a small batch size " +
                "to verify behavior before running at scale."
        }

        assertThatThrownBy {
            if (useExposedEntity) {
                backfila.createDryRun<ExposedPublishableEntityBackfill>(
                    parameters = ExposedPublishableEntityBackfillParameters(
                        entityClass = DbTestPublishableEntity::class.qualifiedName!!,
                        targetServiceName = ALL_SERVICES_UNSAFE,
                    ),
                ).execute()
            } else {
                backfila.createDryRun<PublishableEntityBackfill>(
                    parameters = PublishableEntityBackfillParameters(
                        entityClass = DbTestPublishableEntity::class.qualifiedName!!,
                        targetServiceName = ALL_SERVICES_UNSAFE,
                    ),
                ).execute()
            }
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage(expectedMessage)
    }

    @Test
    @RunJobs
    fun `ignores events filtered from EventFilter`() {
        createEntity(name = WRONG_SOT_NAME)

        runBackfill(serviceName = ALL_SERVICES_UNSAFE)

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `publishes events matching filter`() {
        createEntity(name = "one", country = Country.CAN, otherName = "uno")
        createEntity(name = "two", country = Country.USA, otherName = "dos")
        createEntity(name = "three", country = Country.CAN, otherName = "uno1")
        createEntity(name = "four", active = false, country = Country.GBR)

        runBackfill("active=0,id!=0")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>().single().name).isEqualTo("four")

        runSqlFilterBackfill("active=0,id!=0")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>().single().name).isEqualTo("four")

        runBackfill("active=true")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder(
                "one",
                "two",
                "three",
            )

        runBackfill("country=CAN")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder(
                "one",
                "three",
            )

        runBackfill("other.name=tres")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>()).isEmpty()

        runBackfill("country=USA, other.name=dos")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactly(
                "two",
            )

        runSqlFilterBackfill("country=USA AND other.name=dos")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactly(
                "two",
            )

        runBackfill("country=USA, other.name=uno")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>()).isEmpty()

        runSqlFilterBackfill("country=USA AND other.name=uno")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>()).isEmpty()

        clock.advance(1, TimeUnit.DAYS)

        createEntity("five", active = true, country = Country.CAN)

        runBackfill("createdAt>${clock.currentDateTime().minusHours(1)}")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactly(
                "five",
            )

        runBackfill("country!=USA")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder(
                "one",
                "three",
                "four",
                "five",
            )

        createEntity("six", country = Country.USA, otherName = "exist")

        runBackfill("other.name IS NOT NULL")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder(
                "one",
                "two",
                "three",
                "six",
            )

        runBackfill("other IS NULL")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder(
                "four",
                "five",
            )

        runBackfill("namedEntity.name=one")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>().single().name).isEqualTo("one")

        createEntity(name = "seven", country = Country.USA, otherName = "2uno")

        runBackfill("other.name LIKE %uno")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder(
                "one",
                "seven",
            )

        runBackfill("other.name LIKE %uno%")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder(
                "one",
                "three",
                "seven",
            )

        val token = Token.generate<TEST_TYPE>()
        createEntity(name = "eight", token = token)

        runBackfill("token=${token.id}")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder("eight")
    }

    @Test
    @RunJobs
    fun `sends events over rpc`() {
        configVars.overrideConfigValue(CoreConfigKey.AWS_REGION, "test-region")

        val token = "ttt_123".toToken<TEST_TYPE>()
        createEntity(name = "foo", token = token)

        runBackfill(serviceName = "omegastar")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>()).isEmpty()

        val eventPayload = eventBackfillClient.events.getValue("test-publishable-entities").single()
        val eventWrapper = gson.fromJson<EventWrapper<TestPublishableEntityEvent>>(
            eventPayload,
            TestPublishableEntityEvent::class.eventWrapperType(),
        )

        assertThat(eventWrapper).isEqualTo(
            EventWrapper(
                event = TestPublishableEntityEvent(
                    active = true,
                    country = Country.CAN,
                    emittingService = ServiceName("test"),
                    name = "foo",
                    token = token,
                ),
                published_at = DateTime.parse("2016-01-01T00:00:00.000Z"),
                dispatched_at = DateTime.parse("2016-01-01T00:00:00.000Z"),
                publisher_region = "test-region",
                publisher = "test",
                publisher_environment = Env.TEST,
                root_operation_id = null,
                root_operation_type = null,
            ),
        )
    }

    @Test
    @RunJobs
    fun `sends events over retrofit to backend`() {
        configVars.overrideConfigValue(CoreConfigKey.AWS_REGION, "test-region")

        val token = "ttt_123".toToken<TEST_TYPE>()
        createEntity(name = "foo", token = token)

        runBackfill(serviceName = "backend")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>()).isEmpty()

        val eventPayload = eventProcessingServiceApi.events.getValue("test-publishable-entities").single()
        val eventWrapper = gson.fromJson<EventWrapper<TestPublishableEntityEvent>>(
            eventPayload,
            TestPublishableEntityEvent::class.eventWrapperType(),
        )

        assertThat(eventWrapper).isEqualTo(
            EventWrapper(
                event = TestPublishableEntityEvent(
                    active = true,
                    country = Country.CAN,
                    emittingService = ServiceName("test"),
                    name = "foo",
                    token = token,
                ),
                published_at = DateTime.parse("2016-01-01T00:00:00.000Z"),
                dispatched_at = DateTime.parse("2016-01-01T00:00:00.000Z"),
                publisher_region = "test-region",
                publisher = "test",
                publisher_environment = Env.TEST,
                root_operation_id = null,
                root_operation_type = null,
            ),
        )
    }

    @Test
    @RunJobs
    fun `in filter validates inputs and publishes correct events`() {
        val token = "ttt_123".toToken<TEST_TYPE>()
        createEntity(name = "foo", token = token)

        val token2 = "ttt_345".toToken<TEST_TYPE>()
        createEntity(name = "foo2", token = token2)

        val token3 = "ttt_678".toToken<TEST_TYPE>()
        createEntity(name = "foo3", token = token3)

        runSqlFilterBackfill(filter = "token IN (${token.id},${token3.id})")
        val events = eventBus.takeEvents<TestPublishableEntityEvent>()
        assertThat(events).hasSize(2)
        assertThat(events).extracting<Token<TEST_TYPE>> { it.token }
            .containsExactlyInAnyOrder(token, token3)

        runSqlFilterBackfill(filter = "token IN (${token.id},${token3.id}) AND namedEntity.name IN (foo2,foo3,foo4)")
        val newEvents = eventBus.takeEvents<TestPublishableEntityEvent>()
        assertThat(newEvents).hasSize(1)
        assertThat(newEvents).extracting<Token<TEST_TYPE>> { it.token }
            .containsExactlyInAnyOrder(token3)
    }

    @Test
    @RunJobs
    fun `in filter validates numeric ids and publishes correct events`() {
        val ids = List(3) { createEntity("foo$it") }

        runSqlFilterBackfill(filter = "id IN (${ids[0]},${ids[2]})")

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactlyInAnyOrder("foo0", "foo2")
    }

    @Test
    fun `rejects RHS on IS NULL during validation`() {
        assertRejectsRhs("IS NULL", "is  null")
    }

    @Test
    fun `rejects RHS on IS NOT NULL during validation`() {
        assertRejectsRhs("IS NOT NULL", "is  not  null")
    }

    @Test
    @RunJobs
    fun `forwards excludedConsumerNames to direct event publisher`() {
        createEntity(name = "foo")

        runBackfill(
            serviceName = TARGET_SERVICE_NAME,
            excludedConsumerNames = " ConsumerA , com.faire.ConsumerB ",
        )

        val request = eventBackfillClient.requests.single()
        assertThat(request.eventStreamName).isEqualTo("test-publishable-entities")
        assertThat(request.excludedConsumerNames).containsExactly(
            "ConsumerA",
            "com.faire.ConsumerB",
        )
    }

    @Test
    @RunJobs
    fun `fails loudly when receiver does not acknowledge excludedConsumerNames`() {
        createEntity(name = "foo")
        eventBackfillClient.ignoresExcludedConsumerNames = true

        assertThatThrownBy {
            runBackfill(
                serviceName = TARGET_SERVICE_NAME,
                excludedConsumerNames = "AddressBatchReplicatedEntityEventConsumer",
            )
        }.isIllegalStateException(
            """
            $TARGET_SERVICE_NAME did not apply excludedConsumerNames [AddressBatchReplicatedEntityEventConsumer] and may have delivered to them. Deploy it with excludedConsumerNames support before retrying.
            """.trimIndent(),
        )
    }

    @Test
    @RunJobs
    fun `stops backfila run on first rejected excludedConsumerNames batch`() {
        createEntity(name = "first")
        createEntity(name = "second")
        eventBackfillClient.postEventsHandler = {
            throw ApiException.badRequest("No consumer named UnknownConsumer on stream test-publishable-entities")
        }

        assertThatThrownBy {
            runBackfill(
                serviceName = TARGET_SERVICE_NAME,
                excludedConsumerNames = "UnknownConsumer",
                batchSize = 1,
            )
        }.isBadRequest("No consumer named UnknownConsumer on stream test-publishable-entities")

        assertThat(eventBackfillClient.requests).hasSize(1)
    }

    @Test
    fun `rejects excludedConsumerNames with ALL_SERVICES_UNSAFE during validation`() {
        assertThatThrownBy {
            runBackfill(
                serviceName = ALL_SERVICES_UNSAFE,
                excludedConsumerNames = "AddressBatchReplicatedEntityEventConsumer",
            )
        }.isBadRequest(
            "excludedConsumerNames cannot be used with ALL_SERVICES_UNSAFE. Specify a single targetServiceName.",
        )
    }

    @Test
    fun `rejects malformed excludedConsumerNames during validation`() {
        assertThatThrownBy {
            runBackfill(
                serviceName = TARGET_SERVICE_NAME,
                excludedConsumerNames = "ConsumerA, ,ConsumerB",
            )
        }.isBadRequest("excludedConsumerNames must not contain blank entries")
    }

    private fun assertRejectsRhs(operator: String, sqlVariant: String) {
        val expectedMessage = "$operator clause must not have an associated criteria value"
        assertThatThrownBy { validateFilters(sqlFilter = "other $operator extra") }
            .isIllegalArgumentException(expectedMessage)
        assertThatThrownBy { validateFilters(sqlFilter = "other $sqlVariant extra") }
            .isIllegalArgumentException(expectedMessage)
        assertThatThrownBy { validateFilters(entityFilter = "other ${operator}a") }
            .isIllegalArgumentException(expectedMessage)
    }

    private fun createEntity(
        name: String,
        active: Boolean = true,
        country: Country = Country.CAN,
        otherName: String? = null,
        token: Token<TEST_TYPE> = Token.generate(),
    ): Id<DbTestPublishableEntity> {
        val id = transactor.callPrimary { session ->
            val entity = DbTestPublishableEntity()
            entity.namedEntity.name = name
            entity.active = active
            entity.country = country
            entity.token = token

            if (otherName != null) {
                val other = DbTestEntity()
                other.name = otherName
                session.save(other)
                entity.other = other
            }
            session.save(entity)

            entity.id
        }

        eventBus.clearEvents<TestPublishableEntityEvent>()

        return id
    }

    private fun validateFilters(entityFilter: String? = null, sqlFilter: String? = null) {
        val entityClass = DbTestPublishableEntity::class.qualifiedName!!
        if (useExposedEntity) {
            exposedBackfill.validate(
                BaseBackfillConfig(
                    ExposedPublishableEntityBackfillParameters(
                        entityClass = entityClass,
                        targetServiceName = ALL_SERVICES_UNSAFE,
                        entityFilter = entityFilter,
                        sqlFilter = sqlFilter,
                    ),
                    parametersMap = mapOf(),
                    dryRun = false,
                ),
            )
        } else {
            idBackfill.validate(
                BaseBackfillConfig(
                    PublishableEntityBackfillParameters(
                        entityClass = entityClass,
                        targetServiceName = ALL_SERVICES_UNSAFE,
                        entityFilter = entityFilter,
                        sqlFilter = sqlFilter,
                    ),
                    parametersMap = mapOf(),
                    dryRun = false,
                ),
            )
        }
    }

    private fun runBackfill(
        filter: String? = null,
        serviceName: String = ALL_SERVICES_UNSAFE,
        excludedConsumerNames: String? = null,
        batchSize: Long = 100,
    ) {
        val run = if (useExposedEntity) {
            backfila.createWetRun<ExposedPublishableEntityBackfill>(
                parameters = ExposedPublishableEntityBackfillParameters(
                    entityClass = DbTestPublishableEntity::class.qualifiedName!!,
                    entityFilter = filter,
                    targetServiceName = serviceName,
                    excludedConsumerNames = excludedConsumerNames,
                ),
            )
        } else {
            backfila.createWetRun<PublishableEntityBackfill>(
                parameters = PublishableEntityBackfillParameters(
                    entityClass = DbTestPublishableEntity::class.qualifiedName!!,
                    entityFilter = filter,
                    targetServiceName = serviceName,
                    excludedConsumerNames = excludedConsumerNames,
                ),
            )
        }

        run.batchSize = batchSize
        run.execute()
    }

    private fun runSqlFilterBackfill(
        filter: String? = null,
        serviceName: String = ALL_SERVICES_UNSAFE,
    ) {
        val run = if (useExposedEntity) {
            backfila.createWetRun<ExposedPublishableEntityBackfill>(
                parameters = ExposedPublishableEntityBackfillParameters(
                    entityClass = DbTestPublishableEntity::class.qualifiedName!!,
                    sqlFilter = filter,
                    targetServiceName = serviceName,
                ),
            )
        } else {
            backfila.createWetRun<PublishableEntityBackfill>(
                parameters = PublishableEntityBackfillParameters(
                    entityClass = DbTestPublishableEntity::class.qualifiedName!!,
                    sqlFilter = filter,
                    targetServiceName = serviceName,
                ),
            )
        }

        run.batchSize = 100
        run.execute()
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "use exposed entity = {0}")
        fun getParameters(): List<Array<Any>> {
            return listOf(
                arrayOf(true),
                arrayOf(false),
            )
        }
    }
}

@Singleton
@DisableInjectorCache
private class TestEventFilter @Inject constructor() : EventFilter {
    override fun shouldPublish(event: Event): Boolean {
        return event !is TestPublishableEntityEvent || event.name != WRONG_SOT_NAME
    }
}
