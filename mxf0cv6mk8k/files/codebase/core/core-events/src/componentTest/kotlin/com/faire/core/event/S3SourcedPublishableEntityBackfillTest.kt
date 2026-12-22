package com.faire.core.event

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.api.BadRequestException
import com.faire.api.isBadRequest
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
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.DbTestEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.bindDbEntity
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val TARGET_SERVICE_NAME = "crm"

@TagProductArea(ProductArea.EVENTS)
internal class S3SourcedPublishableEntityBackfillTest {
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
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var env: Env

    private val defaultIdentifiersCsv = "identifiers.csv"

    private fun populateS3Content(
        fileName: String,
        vararg content: String,
    ) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = fileName,
            content = content.joinToString(separator = "\n"),
        )
    }

    @Test
    @RunJobs
    fun `publishes events`() {
        populateS3Content(fileName = defaultIdentifiersCsv, "b_123")
        createEntity(name = "foo", token = "b_123".toToken())

        runBackfill()

        val entityEvent = eventBus.takeEvents<TestPublishableEntityEvent>().single()
        assertThat(entityEvent.name).isEqualTo("foo")
        assertThat(entityEvent.emittingService).isEqualTo(ServiceName("test"))
    }

    @Test
    @RunJobs
    fun `publishes events with ALL_SERVICES_UNSAFE`() {
        populateS3Content(fileName = defaultIdentifiersCsv, "b_123")
        createEntity(name = "foo", token = "b_123".toToken())

        runBackfill(serviceName = ALL_SERVICES_UNSAFE)

        val entityEvent = eventBus.takeEvents<TestPublishableEntityEvent>().single()
        assertThat(entityEvent.name).isEqualTo("foo")
        assertThat(entityEvent.emittingService).isEqualTo(ServiceName("test"))
    }

    @Test
    fun `throws if targetServiceName is blank`() {
        populateS3Content(fileName = defaultIdentifiersCsv, "b_123")
        createEntity(name = "foo", token = "b_123".toToken())

        assertThatThrownBy { runBackfill(serviceName = "") }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage("targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services.")

        assertThatThrownBy { runBackfill(serviceName = "   ") }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage("targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services.")
    }

    @Test
    fun `throws if dry run is used`() {
        val parameters = S3PublishableEntityBackfillParameters(
            entityClass = DbTestPublishableEntity::class.qualifiedName!!,
            bucketSuffix = "temp-deleted-after-30-days",
            identifiersCsv = defaultIdentifiersCsv,
            targetServiceName = ALL_SERVICES_UNSAFE,
            identifierPath = "token",
        )

        assertThatThrownBy {
            val run = backfila.createDryRun<S3SourcedPublishableEntityBackfill>(parameters = parameters)
            run.execute()
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage(
                "Dry-run is not supported for S3SourcedPublishableEntityBackfill. Run in wet-run mode with a small " +
                    "batch size to verify behavior before running at scale.",
            )
    }

    @Test
    fun `throws at creation for an unsupported identifier type`() {
        assertThatThrownBy { runBackfill(identifierPath = "country") }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage("Unsupported identifier type ${Country::class.java}")
    }

    @Test
    fun `throws at creation for a missing identifier path`() {
        assertThatThrownBy { runBackfill(identifierPath = "doesNotExist") }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage(
                "Identifier path doesNotExist not found in entity class ${DbTestPublishableEntity::class.qualifiedName}",
            )
    }

    @Test
    fun `throws at creation for a non-PublishableEntity class`() {
        assertThatThrownBy { runBackfill(entityClass = DbTestEntity::class.qualifiedName!!) }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessage("DbTestEntity is not a PublishableEntity")
    }

    @Test
    @RunJobs
    fun `can use a non-token identifier`() {
        populateS3Content(fileName = defaultIdentifiersCsv, "foo")
        createEntity(name = "foo", token = "b_123".toToken())

        runBackfill(identifierPath = "namedEntity.name")

        val entityEvent = eventBus.takeEvents<TestPublishableEntityEvent>().single()
        assertThat(entityEvent.name).isEqualTo("foo")
        assertThat(entityEvent.emittingService).isEqualTo(ServiceName("test"))
    }

    @Test
    @RunJobs
    fun `can use the id as the identifier`() {
        val id = createEntity(name = "foo", token = "b_123".toToken())
        populateS3Content(fileName = defaultIdentifiersCsv, id.longValue().toString())

        runBackfill(identifierPath = "id")

        val entityEvent = eventBus.takeEvents<TestPublishableEntityEvent>().single()
        assertThat(entityEvent.name).isEqualTo("foo")
        assertThat(entityEvent.emittingService).isEqualTo(ServiceName("test"))
    }

    @Test
    @RunJobs
    fun `sends events over rpc`() {
        populateS3Content(fileName = defaultIdentifiersCsv, "ttt_123")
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

    private fun createEntity(
        name: String,
        token: Token<TEST_TYPE>,
        active: Boolean = true,
        country: Country = Country.CAN,
        otherName: String? = null,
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

    @Test
    @RunJobs
    fun `forwards excludedConsumerNames to direct event publisher and rejects broadcast`() {
        populateS3Content(fileName = defaultIdentifiersCsv, "b_123")
        createEntity(name = "foo", token = "b_123".toToken())

        assertThatThrownBy {
            runBackfill(
                serviceName = ALL_SERVICES_UNSAFE,
                excludedConsumerNames = "AddressBatchReplicatedEntityEventConsumer",
            )
        }.isBadRequest(
            "excludedConsumerNames cannot be used with ALL_SERVICES_UNSAFE. Specify a single targetServiceName.",
        )

        runBackfill(
            serviceName = TARGET_SERVICE_NAME,
            excludedConsumerNames = "AddressBatchReplicatedEntityEventConsumer",
        )

        val request = eventBackfillClient.requests.single()
        assertThat(request.eventStreamName).isEqualTo("test-publishable-entities")
        assertThat(request.excludedConsumerNames).containsExactly("AddressBatchReplicatedEntityEventConsumer")
    }

    @Test
    @RunJobs
    fun `fails backfila run when receiver rejects excludedConsumerNames batch`() {
        populateS3Content(fileName = defaultIdentifiersCsv, "b_123")
        createEntity(name = "foo", token = "b_123".toToken())
        eventBackfillClient.postEventsHandler = {
            throw ApiException.badRequest("No consumer named UnknownConsumer on stream test-publishable-entities")
        }

        assertThatThrownBy {
            runBackfill(
                serviceName = TARGET_SERVICE_NAME,
                excludedConsumerNames = "UnknownConsumer",
            )
        }.isBadRequest("No consumer named UnknownConsumer on stream test-publishable-entities")
    }

    private fun runBackfill(
        identifierPath: String = "token",
        serviceName: String = ALL_SERVICES_UNSAFE,
        entityClass: String = DbTestPublishableEntity::class.qualifiedName!!,
        excludedConsumerNames: String? = null,
    ) {
        val parameters = S3PublishableEntityBackfillParameters(
            entityClass = entityClass,
            bucketSuffix = "temp-deleted-after-30-days",
            identifiersCsv = defaultIdentifiersCsv,
            targetServiceName = serviceName,
            identifierPath = identifierPath,
            excludedConsumerNames = excludedConsumerNames,
        )

        val run = backfila.createWetRun<S3SourcedPublishableEntityBackfill>(parameters = parameters)
        run.batchSize = 100
        run.execute()
    }
}
