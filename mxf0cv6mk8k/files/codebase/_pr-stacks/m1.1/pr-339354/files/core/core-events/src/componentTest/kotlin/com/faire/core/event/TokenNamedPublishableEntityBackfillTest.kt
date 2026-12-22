package com.faire.core.event

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.ServiceName
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.owned_tokens.SimpleFakeOwnedTokenHandlerServiceModule
import com.faire.persistence.DbTestEntity
import com.faire.persistence.DbTestEntityTable
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.bindDbEntity
import com.faire.persistence.createYawnCriteria
import com.faire.settings.DefaultSettingsModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.validation.interceptor.RealValidationExecutor
import com.faire.validation.interceptor.ValidationExecutor
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import kotlin.reflect.KClass

private const val EXPOSED_ACTIVE_BY_COUNTRY_FILTER = "EXPOSED_ACTIVE_BY_COUNTRY"
private const val EXPOSED_SKIP_ORPHANS_FILTER = "EXPOSED_SKIP_ORPHANS"
private const val REMAPPED_EXPOSED_FILTER = "REMAPPED_EXPOSED"
private const val CUSTOM_ID_TOKEN_FILTER = "CUSTOM_ID_TOKEN"
private const val NON_PUBLISHABLE_FILTER = "NON_PUBLISHABLE"
private const val ORPHAN_NAME_PREFIX = "orphan-"

@TagProductArea(ProductArea.EVENTS)
@DisableInjectorCache
internal class TokenNamedPublishableEntityBackfillTest {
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
            SimpleFakeOwnedTokenHandlerServiceModule(),
            TestPublishableEntityBackfillModule,
            object : KAbstractModule() {
                override fun configure() {
                    binder().bindDbEntity<DbTestPublishableEntity>()
                    binder().bindDbEntity<DbTestPublishableEntityWithRemappedToken>()
                    binder().bindDbEntity<DbTestCustomIdTokenPublishableEntity>()
                    install(PublishableEntityModule<DbTestPublishableEntity>())
                    install(PublishableEntityModule<DbTestPublishableEntityWithRemappedToken>())
                    install(PublishableEntityModule<DbTestCustomIdTokenPublishableEntity>())

                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()
                    bind<ValidationExecutor>().to<RealValidationExecutor>()
                    bindSet<EventFilter> { }

                    NamedEventBackfillFilterModule.bindFilter<ExposedActiveByCountryFilter>(
                        binder(),
                        EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
                    )
                    NamedEventBackfillFilterModule.bindFilter<ExposedSkipOrphansFilter>(
                        binder(),
                        EXPOSED_SKIP_ORPHANS_FILTER,
                    )
                    NamedEventBackfillFilterModule.bindFilter<RemappedExposedFilter>(
                        binder(),
                        REMAPPED_EXPOSED_FILTER,
                    )
                    NamedEventBackfillFilterModule.bindFilter<CustomIdTokenFilter>(
                        binder(),
                        CUSTOM_ID_TOKEN_FILTER,
                    )
                    NamedEventBackfillFilterModule.bindFilter<NonPublishableEntityFilter>(
                        binder(),
                        NON_PUBLISHABLE_FILTER,
                    )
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
    private lateinit var eventBackfillClient: FakeEventBackfillClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Test
    @RunJobs
    fun `filters DbExposedEntity rows using decoded proto params and publishes matching events`() {
        createExposedEntity(name = "can-active", active = true, country = Country.CAN)
        createExposedEntity(name = "can-inactive", active = false, country = Country.CAN)
        createExposedEntity(name = "usa-active", active = true, country = Country.USA)

        runBackfill(
            filterName = EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
            filterParamsJson = """{"eventStreamName":"CAN"}""",
            targetServiceName = ALL_SERVICES_UNSAFE,
        )

        val events = eventBus.takeEvents<TestPublishableEntityEvent>()
        assertThat(events).extracting<String> { it.name }.containsExactly("can-active")
        assertThat(events.single().emittingService).isEqualTo(ServiceName("test"))
    }

    @Test
    @RunJobs
    fun `backfills DbExposedEntity with remapped token SQL column`() {
        createRemappedExposedEntity(name = "remapped-can", country = Country.CAN)
        createRemappedExposedEntity(name = "remapped-usa", country = Country.USA)

        runBackfill(
            filterName = REMAPPED_EXPOSED_FILTER,
            filterParamsJson = """{"eventStreamName":"CAN"}""",
            targetServiceName = ALL_SERVICES_UNSAFE,
        )

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactly("remapped-can")
    }

    @Test
    @RunJobs
    fun `backfills non-exposed entity keyed by custom @Id token property`() {
        val canToken = Token.generate<TEST_TYPE>()
        val usaToken = Token.generate<TEST_TYPE>()
        createCustomIdTokenEntity(name = "pref-can", country = Country.CAN, token = canToken)
        createCustomIdTokenEntity(name = "pref-usa", country = Country.USA, token = usaToken)

        runBackfill(
            filterName = CUSTOM_ID_TOKEN_FILTER,
            filterParamsJson = """{"eventStreamName":"CAN"}""",
            targetServiceName = ALL_SERVICES_UNSAFE,
        )

        val event = eventBus.takeEvents<TestPublishableEntityEvent>().single()
        assertThat(event.name).isEqualTo("pref-can")
        assertThat(event.token).isEqualTo(canToken)
    }

    @Test
    @RunJobs
    fun `applies custom loadBatch override and skips empty filtered batches`() {
        createExposedEntity(name = "keep-1", country = Country.CAN)
        createExposedEntity(name = "${ORPHAN_NAME_PREFIX}skip-1", country = Country.CAN)
        createExposedEntity(name = "${ORPHAN_NAME_PREFIX}skip-2", country = Country.USA)

        runBackfill(
            filterName = EXPOSED_SKIP_ORPHANS_FILTER,
            filterParamsJson = """{"eventStreamName":"CAN"}""",
            targetServiceName = ALL_SERVICES_UNSAFE,
        )

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactly("keep-1")

        runBackfill(
            filterName = EXPOSED_SKIP_ORPHANS_FILTER,
            filterParamsJson = """{"eventStreamName":"USA"}""",
            targetServiceName = "shipping-worker",
        )

        assertThat(eventBackfillClient.requests).isEmpty()
    }

    @Test
    @RunJobs
    fun `forwards excludedConsumerNames over RPC to target service`() {
        configVars.overrideConfigValue(CoreConfigKey.AWS_REGION, "test-region")

        val token = Token.generate<TEST_TYPE>()
        createExposedEntity(name = "foo", country = Country.CAN, token = token)

        runBackfill(
            filterName = EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
            filterParamsJson = """{"eventStreamName":"CAN"}""",
            targetServiceName = "shipping-worker",
            excludedConsumerNames = " ConsumerA , ConsumerB , ",
        )

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>()).isEmpty()

        val request = eventBackfillClient.requests.single()
        assertThat(request.eventStreamName).isEqualTo("test-publishable-entities")
        assertThat(request.excludedConsumerNames).containsExactlyInAnyOrder("ConsumerA", "ConsumerB")

        val eventWrapper = gson.fromJson<EventWrapper<TestPublishableEntityEvent>>(
            request.events.single(),
            TestPublishableEntityEvent::class.eventWrapperType(),
        )
        assertThat(eventWrapper.event.name).isEqualTo("foo")
        assertThat(eventWrapper.event.token).isEqualTo(token)
    }

    @Test
    fun `rejects dry run`() {
        assertThatThrownBy {
            backfila.createDryRun<TokenNamedPublishableEntityBackfill>(
                parameters = TokenNamedPublishableEntityBackfillParameters(
                    filterName = EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
                    filterParamsJson = """{"eventStreamName":"CAN"}""",
                    targetServiceName = ALL_SERVICES_UNSAFE,
                ),
            ).execute()
        }.isBadRequest(
            "Dry-run is not supported for TokenNamedPublishableEntityBackfill. Run in wet-run mode with a small " +
                "batch size to verify behavior before running at scale.",
        )
    }

    @Test
    fun `rejects unknown or blank filterName`() {
        assertThatThrownBy {
            runBackfill(
                filterName = "DOES_NOT_EXIST",
                filterParamsJson = """{"eventStreamName":"CAN"}""",
                targetServiceName = ALL_SERVICES_UNSAFE,
            )
        }.isBadRequest("Unknown named event backfill filter: DOES_NOT_EXIST")

        assertThatThrownBy {
            runBackfill(
                filterName = "   ",
                filterParamsJson = """{"eventStreamName":"CAN"}""",
                targetServiceName = ALL_SERVICES_UNSAFE,
            )
        }.isBadRequest("filterName is required.")
    }

    @Test
    fun `rejects blank targetServiceName`() {
        assertThatThrownBy {
            runBackfill(
                filterName = EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
                filterParamsJson = """{"eventStreamName":"CAN"}""",
                targetServiceName = "  ",
            )
        }.isBadRequest(
            "targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services.",
        )
    }

    @Test
    fun `rejects excludedConsumerNames when targeting ALL_SERVICES_UNSAFE`() {
        assertThatThrownBy {
            runBackfill(
                filterName = EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
                filterParamsJson = """{"eventStreamName":"CAN"}""",
                targetServiceName = ALL_SERVICES_UNSAFE,
                excludedConsumerNames = "ConsumerA",
            )
        }.isBadRequest("excludedConsumerNames is only supported when targeting a specific service")
    }

    @Test
    fun `rejects invalid filterParamsJson and proto validation violations`() {
        assertThatThrownBy {
            runBackfill(
                filterName = EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
                filterParamsJson = "   ",
                targetServiceName = ALL_SERVICES_UNSAFE,
            )
        }
            .isBadRequest()
            .hasMessageContaining("filterParamsJson must not be blank")

        assertThatThrownBy {
            runBackfill(
                filterName = EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
                filterParamsJson = "{not-json",
                targetServiceName = ALL_SERVICES_UNSAFE,
            )
        }
            .isBadRequest()
            .hasMessageContaining("Invalid filterParamsJson for PostEventsRequest")

        val tooManyConsumers = (1..51).joinToString(",") { "\"Consumer$it\"" }
        assertThatThrownBy {
            runBackfill(
                filterName = EXPOSED_ACTIVE_BY_COUNTRY_FILTER,
                filterParamsJson = """{"eventStreamName":"CAN","excludedConsumerNames":[$tooManyConsumers]}""",
                targetServiceName = ALL_SERVICES_UNSAFE,
            )
        }
            .isBadRequest()
            .hasMessageContaining("excludedConsumerNames: must be at most 50")
    }

    @Test
    fun `rejects filter whose entityClass is not a PublishableEntity`() {
        assertThatThrownBy {
            runBackfill(
                filterName = NON_PUBLISHABLE_FILTER,
                filterParamsJson = """{"eventStreamName":"CAN"}""",
                targetServiceName = ALL_SERVICES_UNSAFE,
            )
        }.isBadRequest("DbTestEntity is not a PublishableEntity")
    }

    private fun createExposedEntity(
        name: String,
        active: Boolean = true,
        country: Country = Country.CAN,
        token: Token<TEST_TYPE> = Token.generate(),
    ) {
        transactor.callPrimary { session ->
            val entity = DbTestPublishableEntity()
            entity.namedEntity.name = name
            entity.active = active
            entity.country = country
            entity.token = token
            session.save(entity)
        }
        eventBus.clearEvents<TestPublishableEntityEvent>()
    }

    private fun createRemappedExposedEntity(
        name: String,
        country: Country = Country.CAN,
        token: Token<TEST_TYPE> = Token.generate(),
    ) {
        transactor.callPrimary { session ->
            val entity = DbTestPublishableEntityWithRemappedToken()
            entity.namedEntity.name = name
            entity.active = true
            entity.country = country
            entity.token = token
            session.save(entity)
        }
        eventBus.clearEvents<TestPublishableEntityEvent>()
    }

    private fun createCustomIdTokenEntity(
        name: String,
        country: Country = Country.CAN,
        token: Token<TEST_TYPE> = Token.generate(),
    ) {
        transactor.callPrimary { session ->
            val entity = DbTestCustomIdTokenPublishableEntity()
            entity.productOptionToken = token
            entity.name = name
            entity.active = true
            entity.country = country
            session.save(entity)
        }
        eventBus.clearEvents<TestPublishableEntityEvent>()
    }

    private fun runBackfill(
        filterName: String,
        filterParamsJson: String,
        targetServiceName: String,
        excludedConsumerNames: String? = null,
    ) {
        val run = backfila.createWetRun<TokenNamedPublishableEntityBackfill>(
            parameters = TokenNamedPublishableEntityBackfillParameters(
                filterName = filterName,
                filterParamsJson = filterParamsJson,
                targetServiceName = targetServiceName,
                excludedConsumerNames = excludedConsumerNames,
            ),
        )
        run.batchSize = 100
        run.execute()
    }
}

private class ExposedActiveByCountryFilter @Inject constructor() :
    NamedEventBackfillFilter<DbTestPublishableEntity, Token<TEST_TYPE>, PostEventsRequest> {
    override val name: String = EXPOSED_ACTIVE_BY_COUNTRY_FILTER
    override val entityClass: KClass<DbTestPublishableEntity> = DbTestPublishableEntity::class
    override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class

    override fun buildCriteria(
        session: ReadSession,
        params: PostEventsRequest,
    ): EntityYawnQueryBuilder<DbTestPublishableEntity, *> {
        return session.createYawnCriteria(DbTestPublishableEntityTable) { entity ->
            addEq(entity.active, true)
            addEq(entity.country, Country.valueOf(params.eventStreamName!!))
        }
    }
}

private class ExposedSkipOrphansFilter @Inject constructor() :
    NamedEventBackfillFilter<DbTestPublishableEntity, Token<TEST_TYPE>, PostEventsRequest> {
    override val name: String = EXPOSED_SKIP_ORPHANS_FILTER
    override val entityClass: KClass<DbTestPublishableEntity> = DbTestPublishableEntity::class
    override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class

    override fun buildCriteria(
        session: ReadSession,
        params: PostEventsRequest,
    ): EntityYawnQueryBuilder<DbTestPublishableEntity, *> {
        return session.createYawnCriteria(DbTestPublishableEntityTable) { entity ->
            addEq(entity.country, Country.valueOf(params.eventStreamName!!))
        }
    }

    override fun loadBatch(
        session: ReadSession,
        keys: List<Token<TEST_TYPE>>,
    ): List<DbTestPublishableEntity> {
        return super.loadBatch(session, keys)
            .filterNot { it.namedEntity.name.startsWith(ORPHAN_NAME_PREFIX) }
    }
}

private class RemappedExposedFilter @Inject constructor() :
    NamedEventBackfillFilter<DbTestPublishableEntityWithRemappedToken, Token<TEST_TYPE>, PostEventsRequest> {
    override val name: String = REMAPPED_EXPOSED_FILTER
    override val entityClass: KClass<DbTestPublishableEntityWithRemappedToken> =
        DbTestPublishableEntityWithRemappedToken::class
    override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class

    override fun buildCriteria(
        session: ReadSession,
        params: PostEventsRequest,
    ): EntityYawnQueryBuilder<DbTestPublishableEntityWithRemappedToken, *> {
        return session.createYawnCriteria(DbTestPublishableEntityWithRemappedTokenTable) { entity ->
            addEq(entity.country, Country.valueOf(params.eventStreamName!!))
        }
    }
}

private class CustomIdTokenFilter @Inject constructor() :
    NamedEventBackfillFilter<DbTestCustomIdTokenPublishableEntity, Token<TEST_TYPE>, PostEventsRequest> {
    override val name: String = CUSTOM_ID_TOKEN_FILTER
    override val entityClass: KClass<DbTestCustomIdTokenPublishableEntity> =
        DbTestCustomIdTokenPublishableEntity::class
    override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class

    override fun buildCriteria(
        session: ReadSession,
        params: PostEventsRequest,
    ): EntityYawnQueryBuilder<DbTestCustomIdTokenPublishableEntity, *> {
        return session.createYawnCriteria(DbTestCustomIdTokenPublishableEntityTable) { entity ->
            addEq(entity.country, Country.valueOf(params.eventStreamName!!))
        }
    }
}

private class NonPublishableEntityFilter @Inject constructor() :
    NamedEventBackfillFilter<DbTestEntity, Token<TEST_TYPE>, PostEventsRequest> {
    override val name: String = NON_PUBLISHABLE_FILTER
    override val entityClass: KClass<DbTestEntity> = DbTestEntity::class
    override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class

    override fun buildCriteria(
        session: ReadSession,
        params: PostEventsRequest,
    ): EntityYawnQueryBuilder<DbTestEntity, *> {
        return session.createYawnCriteria(DbTestEntityTable) { }
    }
}
