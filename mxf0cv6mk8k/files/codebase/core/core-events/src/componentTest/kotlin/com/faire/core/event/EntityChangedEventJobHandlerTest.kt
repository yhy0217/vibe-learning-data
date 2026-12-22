package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ServiceName
import com.faire.core.event.metrics.EntityChangedEventHandlerAttemptsMetric
import com.faire.core.event.metrics.EntityChangedEventHandlerFailuresMetric
import com.faire.core.event.metrics.EntityChangedEventHandlerTimeSinceChangedMetric
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.LogMetadataKeys.PRODUCT_AREA
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.time.TestClock
import com.faire.core.tracing.trace
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.model.TypedMetric
import com.faire.persistence.CompositeId
import com.faire.persistence.DatabaseSelector
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTestEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Id
import com.faire.persistence.NoMigrationConfig
import com.faire.persistence.PrimaryKeySerializer
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializablePrimaryKeyToken
import com.faire.persistence.Transactor
import com.faire.persistence.bindDbEntity
import com.faire.persistence.toId
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.tracer.TestTracerModule
import com.faire.yawn.YawnEntity
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Embedded
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import kotlin.reflect.full.findAnnotation

@TagProductArea(ProductArea.EVENTS)
@ExtendWith(TestMetricsExtension::class)
internal class EntityChangedEventJobHandlerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            RealEventPublisherModule(),
            TestJobPublisherModule(),
            DefaultSettingsModule(),
            DatabaseSelectorModule(),
            NoopStringTranslatorModule,
            BaseGsonTypeAdapterModule(),
            TestTracerModule,
            object : KAbstractModule() {
                override fun configure() {
                    binder().bindDbEntity<DbTestPublishableEntity>()
                    binder().bindDbEntity<DbTestPublishableEntityToken>()
                    binder().bindDbEntity<DbTestPublishableEntityCompositeId>()
                    binder().bindDbEntity<DbTestPublishableEntityIdClass>()
                    install(PublishableEntityModule<DbTestPublishableEntity>())

                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var primaryKeySerializer: PrimaryKeySerializer

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobHandler: EntityChangedEventJobHandler

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var serviceName: ServiceName

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var databaseSelectorHolder: ActionScoped<DatabaseSelector>

    @Inject
    private lateinit var databaseSelectorActionScopeManager: DatabaseSelector.Companion.ActionScopeManager

    private val dbTestPublishableEntity: DbTestPublishableEntity = DbTestPublishableEntity()

    private lateinit var testPublishableEntityEvent: TestPublishableEntityEvent

    @Before
    fun setUp() {
        RecordedMetrics.clear()
        dbTestPublishableEntity.active = true
        dbTestPublishableEntity.namedEntity.name = "foo"
        dbTestPublishableEntity.country = Country.CAN
        dbTestPublishableEntity.token = Token.generate()

        testPublishableEntityEvent = TestPublishableEntityEvent(
            active = true,
            name = "foo",
            country = Country.CAN,
            token = dbTestPublishableEntity.token,
            emittingService = serviceName,
        )
    }

    // When deploying, the worker pods might not see a code change to make a DbEntity into a PublishableEntity.  This
    // means the job handler won't be able to call getEvent on it.  The job handler should just ignore these.
    @Test
    fun `no crash if entity not a PublishableEntity`() {
        jobPublisher.runJobs(true)

        val id = transactor.callPrimary { session ->
            session.save(DbTestEntity()).id
        }
        jobPublisher.publish(
            EntityChangedEventJob(
                entityDescriptors = setOf(entityDescriptor(id, 0)),
                entityTableName = "fake_table",
                entityChangedAt = clock.currentDateTime(),
            ),
        )

        assertThat(eventBus.publishedEvents()).isEmpty()
    }

    @Test
    fun `job is skipped if not a known DbEntity`() {
        jobPublisher.runJobs(true)

        jobPublisher.publish(
            EntityChangedEventJob(
                entityDescriptors = setOf(entityDescriptor(1.toId(), 1)),
                entityTableName = "fake_table",
                entityChangedAt = clock.currentDateTime(),
            ),
        )
        assertThat(eventBus.publishedEvents()).isEmpty()
    }

    @Test
    fun `correct tagging on span for a PublishableEntity`() {
        val id = transactor.callPrimary { session ->
            val entity = DbTestPublishableEntity()
            entity.namedEntity.name = "foo"
            entity.country = Country.CAN
            entity.token = "t_123".toToken()
            session.save(entity).id
        }

        val entityChangedEventJob = EntityChangedEventJob(
            entityDescriptors = setOf(entityDescriptor(id, 0)),
            entityTableName = DbTestPublishableEntity::class.findAnnotation<Table>()!!.name,
            entityChangedAt = clock.currentDateTime(),
        )
        val handleSpanId = tracer.trace(operation = "test.handle") { span ->
            jobHandler.handle(entityChangedEventJob)
            (span as MockSpan).context().spanId()
        }

        val handlerTransactionSpan = tracer.finishedSpans().single {
            it.operationName() == "transaction.run" && it.parentId() == handleSpanId
        }
        assertThat(handlerTransactionSpan.tags()[PRODUCT_AREA]).isEqualTo(
            ProductAreaTagProvider.of(ProductArea.EVENTS).normalizedName,
        )

        val lastJobSpan = tracer.finishedSpans().last { it.operationName() == "job.run" }
        assertThat(lastJobSpan.tags()[EntityChangedEventJobHandler.TAG_JOB_ENTITY]).isEqualTo(
            DbTestPublishableEntity::class.java.name,
        )
        assertThat(lastJobSpan.tags()[PRODUCT_AREA]).isEqualTo(
            ProductAreaTagProvider.of(ProductArea.EVENTS).normalizedName,
        )
    }

    @Test
    fun `metric is published for delay from entity change to event publish`() {
        val id = transactor.callPrimary { session ->
            val entity = DbTestPublishableEntity()
            entity.namedEntity.name = "foo"
            entity.country = Country.CAN
            entity.token = "t_123".toToken()

            session.save(entity).id
        }
        eventBus.clearEvents<TestPublishableEntityEvent>()
        RecordedMetrics.clear()

        // Manually create and handle the job so we can control the time with the Clock
        val oneMinuteOldJob = entityChangedEventJob(id).copy(
            entityChangedAt = clock.currentDateTime().minusMinutes(1),
        )
        jobHandler.handle(oneMinuteOldJob)

        val metric = metricsClient.getLastMetricByTypeAndIdentifier(
            TypedMetric.MetricType.DISTRIBUTION,
            "faire.event.producer.delay-from-entity-change-to-publish",
        )!!
        assertThat(metric.metric.value).isEqualTo(Duration.ofMinutes(1).toMillis().toDouble())

        with(eventBus.takeEventWrappers<TestPublishableEntityEvent>().single()) {
            assertThat(published_at).isEqualTo(clock.currentDateTime().minusMinutes(1))
            assertThat(dispatched_at).isEqualTo(clock.currentDateTime())
        }

        assertThatMetric(EntityChangedEventHandlerTimeSinceChangedMetric)
            .withLabels(
                EntityChangedEventHandlerTimeSinceChangedMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerTimeSinceChangedMetric.Labels.SUCCESS withValue true,
            )
            .hasSumValueOf(Duration.ofMinutes(1).toMillis())

        assertThatMetric(EntityChangedEventHandlerAttemptsMetric)
            .withLabels(
                EntityChangedEventHandlerAttemptsMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerAttemptsMetric.Labels.SUCCESS withValue true,
                EntityChangedEventHandlerAttemptsMetric.Labels.ATTEMPTS withValue 1.toByte(),
            )
            .hasCountOf(1)

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `failures metric is recorded on version divergence retry`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }

        jobHandler.handle(entityChangedEventJob(id, version = 1))

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withLabels(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue EntityChangedEventHandlerFailuresMetric.Outcome.RETRY,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue EntityChangedEventHandlerFailuresMetric.Reason.VERSION_IN_DB_LESS_THAN_IN_JOB,
            )
            .hasCountOf(1)

        assertThatMetric(EntityChangedEventHandlerTimeSinceChangedMetric)
            .withLabels(
                EntityChangedEventHandlerTimeSinceChangedMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerTimeSinceChangedMetric.Labels.SUCCESS withValue false,
            )
            .recordedNoMetrics()
        assertThatMetric(EntityChangedEventHandlerAttemptsMetric)
            .withLabels(
                EntityChangedEventHandlerAttemptsMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerAttemptsMetric.Labels.SUCCESS withValue false,
                EntityChangedEventHandlerAttemptsMetric.Labels.ATTEMPTS.withAnyValue,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `failures metric is recorded on entities not found retry`() {
        val missingId = 99999999L.toId<DbTestPublishableEntity>()

        jobHandler.handle(entityChangedEventJob(missingId, version = 0))

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withLabels(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue EntityChangedEventHandlerFailuresMetric.Outcome.RETRY,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue EntityChangedEventHandlerFailuresMetric.Reason.ENTITIES_NOT_FOUND,
            )
            .hasCountOf(1)

        assertThatMetric(EntityChangedEventHandlerTimeSinceChangedMetric)
            .withLabels(
                EntityChangedEventHandlerTimeSinceChangedMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerTimeSinceChangedMetric.Labels.SUCCESS withValue false,
            )
            .recordedNoMetrics()
        assertThatMetric(EntityChangedEventHandlerAttemptsMetric)
            .withLabels(
                EntityChangedEventHandlerAttemptsMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerAttemptsMetric.Labels.SUCCESS withValue false,
                EntityChangedEventHandlerAttemptsMetric.Labels.ATTEMPTS.withAnyValue,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `onDeadLettered records DLQ metrics for version divergence`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }

        val job = entityChangedEventJob(id)
        val deadLetterMessage = "Publishable entities version in db is less than version in job Foo ids=[1]"
        val jobRun = JobRun.tryLater(deadLetterMessage)
        jobHandler.onDeadLettered(
            job,
            jobRun,
            JobHandler.DeadLetterMetricTags(
                productArea = ProductArea.EVENTS,
                jobPriority = JobPriority.NORMAL,
            ),
        )

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withLabels(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue EntityChangedEventHandlerFailuresMetric.Outcome.DLQ,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue EntityChangedEventHandlerFailuresMetric.Reason.VERSION_IN_DB_LESS_THAN_IN_JOB,
            )
            .hasCountOf(1)

        assertThatMetric(EntityChangedEventHandlerAttemptsMetric)
            .withLabels(
                EntityChangedEventHandlerAttemptsMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerAttemptsMetric.Labels.SUCCESS withValue false,
                EntityChangedEventHandlerAttemptsMetric.Labels.ATTEMPTS withValue 1.toByte(),
            )
            .hasCountOf(1)

        assertThatMetric(EntityChangedEventHandlerTimeSinceChangedMetric)
            .withLabels(
                EntityChangedEventHandlerTimeSinceChangedMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerTimeSinceChangedMetric.Labels.SUCCESS withValue false,
            )
            .hasCountOf(1)
    }

    @Test
    fun `onDeadLettered records DLQ metrics for entities not found`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }

        val job = entityChangedEventJob(id)
        val jobRun = JobRun.tryLater("Could not find any entities Foo for the ids [1] in the job, retry the job")
        jobHandler.onDeadLettered(
            job,
            jobRun,
            JobHandler.DeadLetterMetricTags(
                productArea = ProductArea.EVENTS,
                jobPriority = JobPriority.NORMAL,
            ),
        )

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withLabels(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue EntityChangedEventHandlerFailuresMetric.Outcome.DLQ,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue EntityChangedEventHandlerFailuresMetric.Reason.ENTITIES_NOT_FOUND,
            )
            .hasCountOf(1)
    }

    @Test
    fun `onDeadLettered records DLQ metrics for unknown error`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }

        val job = entityChangedEventJob(id)
        val jobRun = JobRun.retry("some unexpected error message")
        jobHandler.onDeadLettered(
            job,
            jobRun,
            JobHandler.DeadLetterMetricTags(
                productArea = ProductArea.EVENTS,
                jobPriority = JobPriority.NORMAL,
            ),
        )

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withLabels(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue EntityChangedEventHandlerFailuresMetric.Outcome.DLQ,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue EntityChangedEventHandlerFailuresMetric.Reason.UNKNOWN_ERROR,
            )
            .hasCountOf(1)
    }

    @Test
    fun `able to handle job with entityDescriptors`() {
        transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity)
        }

        assertThat(eventBus.publishedEvents().single()).isEqualTo(testPublishableEntityEvent)
    }

    @Test
    fun `able to handle job with no id in entityDescriptors`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }
        eventBus.clearEvents<TestPublishableEntityEvent>()

        val job = entityChangedEventJob(id, version = 0)
        val jobWithoutSerializablePrimaryKey = job.copy(
            entityDescriptors = job.entityDescriptors.mapToSet { it.copy(id = null) },
        )
        jobHandler.handle(jobWithoutSerializablePrimaryKey)
        assertThat(eventBus.publishedEvents().single()).isEqualTo(testPublishableEntityEvent)
    }

    @Test
    fun `when job entityDescriptor version is higher than dbEntity version, job state should be not ready`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }
        val ids = setOf(id)
        val jobWithHigherEntityDescriptorVersion = entityChangedEventJob(id, version = 1)

        with(jobHandler.handle(jobWithHigherEntityDescriptorVersion)) {
            assertThat(state).isEqualTo(RunState.NOT_READY)
            assertThat(message).isEqualTo(
                "Publishable entities version in db is less than version in job ${DbTestPublishableEntity::class.java.name} ids=$ids",
            )
        }

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withLabels(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue EntityChangedEventHandlerFailuresMetric.Outcome.RETRY,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue EntityChangedEventHandlerFailuresMetric.Reason.VERSION_IN_DB_LESS_THAN_IN_JOB,
            )
            .hasCountOf(1)
    }

    @Test
    fun `when job entityDescriptor version is higher than dbEntity version and has missingId, should just retry`() {
        val validId = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }
        val missingId = (-1).toId<DbTestPublishableEntity>()

        val jobWithHigherEntityDescriptorVersionAndMissingId = EntityChangedEventJob(
            entityDescriptors = setOf(entityDescriptor(validId, 1), entityDescriptor(missingId, 0)),
            entityChangedAt = clock.currentDateTime(),
            entityTableName = DbTestPublishableEntity::class.findAnnotation<Table>()!!.name,
        )

        with(jobHandler.handle(jobWithHigherEntityDescriptorVersionAndMissingId)) {
            assertThat(state).isEqualTo(RunState.NOT_READY)
            assertThat(message).isEqualTo(
                "Publishable entities version in db is less than version in job ${DbTestPublishableEntity::class.java.name} ids=${
                    setOf(
                        validId,
                    )
                }",
            )
        }
        // we published only one job when save dbTestPublishableEntity to database
        assertThat(jobPublisher.takePublishedJobs<EntityChangedEventJob>().single().entityDescriptors.map { it.id })
            .doesNotContain(missingId)

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withLabels(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue EntityChangedEventHandlerFailuresMetric.Outcome.RETRY,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue EntityChangedEventHandlerFailuresMetric.Reason.VERSION_IN_DB_LESS_THAN_IN_JOB,
            )
            .hasCountOf(1)
    }

    @Test
    fun `when job could not find any entity, job state should be not ready`() {
        val id = 1L.toId<DbTestPublishableEntity>()
        val ids = setOf(id)
        val jobWithMissingIds = entityChangedEventJob(id, version = 0)
        with(jobHandler.handle(jobWithMissingIds)) {
            assertThat(state).isEqualTo(RunState.NOT_READY)
            assertThat(message).isEqualTo(
                "Could not find any entities ${DbTestPublishableEntity::class.java.name} for the " +
                    "ids $ids in the job, retry the job",
            )
        }

        assertThatMetric(EntityChangedEventHandlerFailuresMetric)
            .withLabels(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue "test_publishable_entity",
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue EntityChangedEventHandlerFailuresMetric.Outcome.RETRY,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue EntityChangedEventHandlerFailuresMetric.Reason.ENTITIES_NOT_FOUND,
            )
            .hasCountOf(1)
    }

    @Test
    fun `when job has partial missing id, we should publish a new job for missing id and process the non-missing ones`() {
        val validId = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }
        eventBus.clearEvents<TestPublishableEntityEvent>()

        val missingId = (-1).toId<DbTestPublishableEntity>()

        val jobWithMissingIds = EntityChangedEventJob(
            entityDescriptors = setOf(entityDescriptor(validId, 0), entityDescriptor(missingId, 0)),
            entityChangedAt = clock.currentDateTime(),
            entityTableName = DbTestPublishableEntity::class.findAnnotation<Table>()!!.name,
        )

        assertThat(jobHandler.handle(jobWithMissingIds).state).isEqualTo(RunState.DONE)

        assertThat(TestErrorAppender.takeLastMessagesContaining("DbTestPublishableEntity"))
            .containsExactly(
                "Republish job for partially missing id [-1] for entities com.faire.core.event.DbTestPublishableEntity",
            )
        assertThat(eventBus.publishedEvents().single()).isEqualTo(testPublishableEntityEvent)
        val jobList = jobPublisher.takePublishedJobs<EntityChangedEventJob>()
        // this is published by the above transaction that saved the dbTestPublishableEntity
        assertThat(jobList.first().entityDescriptors.map { it.id }).containsExactly(validId)
        // this is published by the EntityChangedEventJobHandler for missingId entities
        assertThat(jobList.last().entityDescriptors.map { it.id }).containsExactly(missingId)
    }

    @Test
    fun `able to handle compositeId in job with entityDescriptors`() {
        transactor.callPrimary { session ->
            val entity = DbTestPublishableEntityCompositeId()
            entity.cid = DbTestPublishableEntityCompositeId.DbEntityId("qwerty", Id.of(998))
            entity.active = false
            entity.country = Country.CAF
            entity.token = "t_token".toToken()
            session.save(entity)
        }

        with(eventBus.takeEvents<TestPublishableEntityEvent>().single()) {
            assertThat(active).isFalse()
            assertThat(name).isEqualTo("qwerty")
            assertThat(country).isEqualTo(Country.CAF)
            assertThat(token.id).isEqualTo("t_token")
        }
    }

    @Test
    fun `able to handle token in job with entityDescriptors`() {
        transactor.callPrimary { session ->
            val entity = DbTestPublishableEntityToken(
                token = "t_qwerty".toToken(),
                name = "bar",
                country = Country.CAF,
            )
            session.save(entity)
        }

        with(eventBus.takeEvents<TestPublishableEntityEvent>().single()) {
            assertThat(this.token.id).isEqualTo("t_qwerty")
            assertThat(active).isFalse()
            assertThat(name).isEqualTo("bar")
            assertThat(country).isEqualTo(Country.CAF)
        }
    }

    @Test
    fun `falls back to legacy id lookup when serialized primary key cannot deserialize for token entity`() {
        val token = "t_fallback".toToken<TEST_TYPE>()
        val entity = transactor.callPrimary { session ->
            session.save(
                DbTestPublishableEntityToken(
                    token = token,
                    name = "fallback",
                    country = Country.CAF,
                ),
            )
        }
        eventBus.clearEvents<TestPublishableEntityEvent>()

        val job = EntityChangedEventJob(
            entityDescriptors = setOf(
                EntityDescriptor(
                    id = entity.id,
                    version = entity.version,
                    serializedPrimaryKey = primaryKeySerializer.serialize(entity.id),
                ),
            ),
            entityTableName = DbTestPublishableEntityToken::class.findAnnotation<Table>()!!.name,
            entityChangedAt = clock.currentDateTime(),
        )

        assertThat(jobHandler.handle(job).state).isEqualTo(RunState.DONE)
        with(eventBus.takeEvents<TestPublishableEntityEvent>().single()) {
            assertThat(this.token).isEqualTo(token)
            assertThat(active).isFalse()
            assertThat(name).isEqualTo("fallback")
            assertThat(country).isEqualTo(Country.CAF)
        }
    }

    @Test
    fun `able to handle changing Id annotation from id to token in jobHandler`() {
        val token = "ttt_qwerty".toToken<TEST_TYPE>()
        val id = transactor.callPrimary { session ->
            val entity = DbTestPublishableEntity()
            entity.token = token
            entity.active = false
            entity.namedEntity.name = "bar"
            entity.country = Country.CAF
            session.save(entity).id
        }

        val entityChangedEventJob = jobPublisher.publishedJobs<EntityChangedEventJob>().last()
        with(entityChangedEventJob) {
            assertThat(entityTableName).isEqualTo("test_publishable_entity")
            val entityDescriptor = entityDescriptors.single()
            assertThat(entityDescriptor.serializedPrimaryKey.toString()).isEqualTo("\"$id\"")
            assertThat(entityDescriptor.migratingKey.toString()).isEqualTo("{\"token\":\"ttt_qwerty\"}")
        }

        eventBus.clearEvents<TestPublishableEntityEvent>()

        // If we change which field has the @Id annotation (from id to token),
        // the job handler pod can mismatch the job publisher
        jobHandler.handle(
            entityChangedEventJob.copy(
                entityDescriptors = setOf(
                    entityChangedEventJob.entityDescriptors.single().copy(
                        id = null,
                        serializedPrimaryKey = primaryKeySerializer.serialize(
                            SerializablePrimaryKeyToken<DbTestPublishableEntity, TEST_TYPE>(token),
                        ),
                        migratingKey = primaryKeySerializer.serialize(id),
                    ),
                ),
            ),
        )

        with(eventBus.takeEvents<TestPublishableEntityEvent>().single()) {
            assertThat(this.token).isEqualTo(token)
            assertThat(active).isFalse()
            assertThat(name).isEqualTo("bar")
            assertThat(country).isEqualTo(Country.CAF)
        }
    }

    @Test
    fun `able to handle changing Id annotation from token to id in jobHandler`() {
        val token = "t_qwerty".toToken<TEST_TYPE>()
        val id = transactor.callPrimary { session ->
            val entity = DbTestPublishableEntityToken(
                token = token,
                name = "baz",
                country = Country.CAF,
            )
            session.save(entity).id
        }

        val entityChangedEventJob = jobPublisher.publishedJobs<EntityChangedEventJob>().last()
        with(entityChangedEventJob) {
            assertThat(entityTableName).isEqualTo("test_publishable_and_replicated_entity")
            val entityDescriptor = entityDescriptors.single()
            assertThat(entityDescriptor.serializedPrimaryKey.toString()).isEqualTo("{\"token\":\"t_qwerty\"}")
            assertThat(entityDescriptor.migratingKey.toString()).isEqualTo("\"$id\"")
        }

        eventBus.clearEvents<TestPublishableEntityEvent>()

        // If we change which field has the @Id annotation (from token to id),
        // the job handler pod can mismatch the job publisher
        jobHandler.handle(
            entityChangedEventJob.copy(
                entityDescriptors = setOf(
                    entityChangedEventJob.entityDescriptors.single().copy(
                        id = null,
                        serializedPrimaryKey = primaryKeySerializer.serialize(id),
                        migratingKey = primaryKeySerializer.serialize(
                            SerializablePrimaryKeyToken<DbTestPublishableEntityToken, TEST_TYPE>(token),
                        ),
                    ),
                ),
            ),
        )

        with(eventBus.takeEvents<TestPublishableEntityEvent>().single()) {
            assertThat(this.token).isEqualTo(token)
            assertThat(active).isFalse()
            assertThat(name).isEqualTo("baz")
            assertThat(country).isEqualTo(Country.CAF)
        }
    }

    @Test
    fun `does not lock parent DatabaseSelector when job sourceDatabaseType is set`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }

        actionScope.create(mapOf()).inScope {
            val jobRun = jobHandler.handle(
                EntityChangedEventJob(
                    entityDescriptors = setOf(entityDescriptor(id)),
                    entityTableName = DbTestPublishableEntity::class.findAnnotation<Table>()!!.name,
                    entityChangedAt = clock.currentDateTime(),
                    sourceDatabaseType = DatabaseType.MYSQL,
                ),
            )

            assertThat(jobRun.state).isEqualTo(RunState.DONE)
            assertThat(databaseSelectorHolder.get().isUnset).isTrue()
            databaseSelectorActionScopeManager.withDatabase(
                db = DatabaseType.MYSQL,
                config = NoMigrationConfig,
            ) {
                assertThat(databaseSelectorHolder.get().isSetExplicitly).isTrue()
            }
        }
    }

    @Test
    fun `does not set DatabaseSelector when job sourceDatabaseType is null`() {
        val id = transactor.callPrimary { session ->
            session.save(dbTestPublishableEntity).id
        }

        actionScope.create(mapOf()).inScope {
            jobHandler.handle(
                EntityChangedEventJob(
                    entityDescriptors = setOf(entityDescriptor(id)),
                    entityTableName = DbTestPublishableEntity::class.findAnnotation<Table>()!!.name,
                    entityChangedAt = clock.currentDateTime(),
                ),
            )

            assertThat(databaseSelectorHolder.get().isSetExplicitly).isFalse()
        }
    }

    @Test
    fun `able to handle entity using IdClass in job with entityDescriptors`() {
        transactor.callPrimary { session ->
            val entity = DbTestPublishableEntityIdClass()
            entity.token = "t_qwerty".toToken()
            session.save(entity)
        }

        with(eventBus.takeEvents<TestPublishableEntityEvent>().single()) {
            assertThat(this.token.id).isEqualTo("t_qwerty")
        }
    }

    private fun entityChangedEventJob(
        id: SerializablePrimaryKey<DbTestPublishableEntity>,
        entityTableName: String = DbTestPublishableEntity::class.findAnnotation<Table>()!!.name,
        version: Long = 0,
    ): EntityChangedEventJob {
        return EntityChangedEventJob(
            entityDescriptors = setOf(entityDescriptor(id, version)),
            entityTableName = entityTableName,
            entityChangedAt = clock.currentDateTime(),
        )
    }

    private fun entityDescriptor(
        id: SerializablePrimaryKey<out DbEntity>,
        version: Long = 0,
    ): EntityDescriptor {
        return EntityDescriptor(
            id = id as? Id<out DbEntity>?,
            version = version,
            serializedPrimaryKey = primaryKeySerializer.serialize(id),
        )
    }

    @YawnEntity
    @Suppress("EntityIdGenericTypeMustBeSelf")
    @TagProductArea(ProductArea.TEST)
    @Entity(name = "test_publishable_entity_token")
    @Table(name = "test_publishable_and_replicated_entity")
    internal class DbTestPublishableEntityToken internal constructor() :
        DbTimestampedEntity(),
        DbExposedEntity<TEST_TYPE>,
        PublishableEntity<TestPublishableEntityEvent> {
        @javax.persistence.Id
        override lateinit var token: Token<TEST_TYPE>

        @MigratingId
        @Column
        override lateinit var id: Id<out DbEntity>

        @Column
        @Version
        override var version: Long = 0

        @Embedded
        var namedEntity: DbEmbeddableNamedEntity = DbEmbeddableNamedEntity()
            protected set

        @Column
        var active: Boolean = true

        @Column(length = 3)
        @Enumerated(EnumType.STRING)
        lateinit var country: Country

        constructor(
            token: Token<TEST_TYPE>,
            name: String,
            country: Country,
        ) : this() {
            this.id = Id.generate()
            this.token = token
            this.namedEntity.name = name
            this.active = false
            this.country = country
        }

        override fun getEvent(wireAdapter: WireAdapter): TestPublishableEntityEvent {
            return TestPublishableEntityEvent(
                name = namedEntity.name,
                active = active,
                country = country,
                token = token,
            )
        }
    }

    @YawnEntity
    @TagProductArea(ProductArea.TEST)
    @Entity(name = "test_publishable_entity_comp")
    @Table(name = "test_replicated_entity")
    internal class DbTestPublishableEntityCompositeId internal constructor() :
        DbTimestampedEntity(),
        DbCompositeKeyEntity<DbTestPublishableEntityCompositeId.DbEntityId, DbTestPublishableEntityCompositeId>,
        PublishableEntity<TestPublishableEntityEvent> {

        @Embeddable
        internal data class DbEntityId(
            @Column
            var name: String,

            @Column(name = "other_id")
            override var id: Id<DbTestPublishableEntityCompositeId>,
        ) : CompositeId<DbTestPublishableEntityCompositeId>

        @EmbeddedId
        override lateinit var cid: DbEntityId

        @Column
        @Version
        override var version: Long = 0

        @Column
        var active: Boolean = true

        @Column(length = 3)
        @Enumerated(EnumType.STRING)
        lateinit var country: Country

        @Column
        lateinit var token: Token<TEST_TYPE>

        override fun getEvent(wireAdapter: WireAdapter): TestPublishableEntityEvent {
            return TestPublishableEntityEvent(
                name = cid.name,
                active = active,
                country = country,
                token = token,
            )
        }
    }

    @YawnEntity
    @Suppress("EntityIdGenericTypeMustBeSelf")
    @TagProductArea(ProductArea.TEST)
    @IdClass(DbTestPublishableEntityIdClass.PrimaryKey::class)
    @Entity(name = "test_publishable_entity_id_class")
    @Table(name = "test_images")
    internal class DbTestPublishableEntityIdClass internal constructor() :
        DbTimestampedEntity(),
        DbExposedEntity<TEST_TYPE>,
        PublishableEntity<TestPublishableEntityEvent> {

        @Embeddable
        internal class PrimaryKey : SerializablePrimaryKey<DbTestPublishableEntityIdClass> {
            @Column(name = "token")
            lateinit var token: Token<TEST_TYPE>
        }

        @javax.persistence.Id
        override lateinit var token: Token<TEST_TYPE>

        @Transient
        override val id: Id<out DbEntity> = Id.of(0)

        @Column
        @Version
        override var version: Long = 0

        override fun getEvent(wireAdapter: WireAdapter): TestPublishableEntityEvent {
            return TestPublishableEntityEvent(
                name = "fake",
                active = true,
                country = Country.CAF,
                token = token,
            )
        }
    }
}
