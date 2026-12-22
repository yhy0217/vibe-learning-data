package com.faire.core.event

import com.faire.core.env.Env
import com.faire.core.event.metrics.EntityChangedEventHandlerAttemptsMetric
import com.faire.core.event.metrics.EntityChangedEventHandlerFailuresMetric
import com.faire.core.event.metrics.EntityChangedEventHandlerFailuresMetric.Outcome
import com.faire.core.event.metrics.EntityChangedEventHandlerFailuresMetric.Reason
import com.faire.core.event.metrics.EntityChangedEventHandlerTimeSinceChangedMetric
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.patchLoggingContext
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.setProductArea
import com.faire.core.time.Clock
import com.faire.metrics.MetricsClient
import com.faire.persistence.DatabaseSelector
import com.faire.persistence.DbEntity
import com.faire.persistence.JobDatabaseRouter
import com.faire.persistence.JobReplicationMarkerConfig
import com.faire.persistence.PersistenceInternal
import com.faire.persistence.Transactor
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.slf4j.MDC
import kotlin.reflect.full.findAnnotation

private val logger = Logger.getLogger(ProductArea.EVENTS)

/**
 * This job handler publishes service-to-service events for database entities that have changed recently.
 */
@OptIn(PersistenceInternal::class)
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class EntityChangedEventJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val eventPublisher: EventPublisher,
    private val metricsClient: MetricsClient,
    private val tracer: Tracer,
    private val jobDatabaseRouter: JobDatabaseRouter,
    private val jobPublisher: JobPublisher,
    env: Env,
    private val entityChangedEventLoader: EntityChangedEventLoader,
) : EventBusPublishingJobHandlerBase<EntityChangedEventJob>() {
    @field:com.google.inject.Inject(optional = true)
    private var databaseSelectorActionScopeManager: DatabaseSelector.Companion.ActionScopeManager? = null

    /**
     * In tests, we're only using a single db connection, so there should be no replication lag between the publisher and
     * handler of these jobs. If the handler can't find or publish an event for an entity, that can indicate a bigger
     * issue in our persistence code that can prevent these events from ever being published.
     *
     * Making them errors in tests will cause test failures so we can fix them before they get merged. In production, we
     * don't need to log since the JobRun results will be logged by [com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer]
     * while the republished jobs will be logged by [com.faire.core.jobqueue.RealJobPublisher].
     */
    private val logLevel = if (env.isTest) LogLevel.ERROR else LogLevel.DEBUG

    override fun handle(job: EntityChangedEventJob): JobRun =
        jobDatabaseRouter.withSourceDatabase(job) { jobTransactor -> handleInternal(job, jobTransactor) }

    private fun handleInternal(job: EntityChangedEventJob, jobTransactor: Transactor): JobRun {
        val entityClass: Class<out DbEntity> = entityChangedEventLoader.entityClassFor(job, jobTransactor)
            ?: return JobRun.skip("${job.entityTableName} isn't in the known entities map")

        tracer.activeSpan()?.setTag(TAG_JOB_ENTITY, entityClass.name)

        val productArea = getProductArea(job)
        if (productArea != null) {
            LoggingMdc.patchLoggingContext(productArea)
            tracer.activeSpan()?.setProductArea(productArea)
        }

        try {
            val resolved = entityChangedEventLoader.resolveDescriptors(job, entityClass, jobTransactor)

            val results = withReplicationDatabase(job) {
                jobTransactor.callReplicaReadOnly { session ->
                    entityChangedEventLoader.load(
                        session = session,
                        job = job,
                        entityClass = entityClass,
                        resolved = resolved,
                    )
                }
            }

            // If any of the entities' version is less than the version in the job, then the job might be published in a
            // transaction that has not committed/synced, so we should retry the whole job.
            if (results.idsWithVersionLessThanVersionInJob.isNotEmpty()) {
                val message = MESSAGE_VERSION_IN_DB_LESS_THAN_IN_JOB +
                    " ${entityClass.name} ids=${results.idsWithVersionLessThanVersionInJob}"
                EntityChangedEventHandlerFailuresMetric.increment(
                    EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue job.entityTableName,
                    EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue Outcome.RETRY,
                    EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue Reason.VERSION_IN_DB_LESS_THAN_IN_JOB,
                )
                return JobRun.tryLater(message)
            }

            // If all the ids are missing, then the job might be published in a transaction that has not committed/synced, or it
            // is a missingIdJob, so we should retry the whole job.
            if (results.missingDescriptors.size == resolved.descriptorsByPrimaryKey.size) {
                val message = "$MESSAGE_ENTITIES_NOT_FOUND ${entityClass.name} for the ids ${resolved.descriptorsByPrimaryKey.keys}" +
                    " in the job, retry the job"
                EntityChangedEventHandlerFailuresMetric.increment(
                    EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue job.entityTableName,
                    EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue Outcome.RETRY,
                    EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue Reason.ENTITIES_NOT_FOUND,
                )
                return JobRun.tryLater(message)
            }

            // If part of the ids are missing, it might due to some entity are deleted, so we publish a new job for the missing
            // ids, and process the rest entities, to avoid publishing the existing entities multiple times
            if (results.missingDescriptors.isNotEmpty()) {
                val missingIdJob = job.copy(
                    entityDescriptors = results.missingDescriptors.toSet(),
                )
                jobPublisher.publish(missingIdJob)
                logger.log(
                    level = logLevel,
                    message = "Republish job for partially missing id ${missingIdJob.entityDescriptors.map { it.id }} " +
                        "for entities ${entityClass.name}",
                )
            }

            if (results.events.isNotEmpty()) {
                eventPublisher.publishBatch(results.events, job.entityChangedAt)

                val delaySinceEntityChanged = clock.currentTimeMillis() - job.entityChangedAt.millis
                // TODO: migrate dashboards/alerts to entity_changed_event_handler_time_since_changed{success:true}
                //  and remove this emission.
                metricsClient.addDistributionMeasureV2(
                    metricName = "faire.event.producer.delay-from-entity-change-to-publish",
                    value = delaySinceEntityChanged.toDouble(),
                )
                EntityChangedEventHandlerTimeSinceChangedMetric.record(
                    delaySinceEntityChanged,
                    EntityChangedEventHandlerTimeSinceChangedMetric.Labels.ENTITY_TABLE withValue job.entityTableName,
                    EntityChangedEventHandlerTimeSinceChangedMetric.Labels.SUCCESS withValue true,
                )
                EntityChangedEventHandlerAttemptsMetric.increment(
                    EntityChangedEventHandlerAttemptsMetric.Labels.ENTITY_TABLE withValue job.entityTableName,
                    EntityChangedEventHandlerAttemptsMetric.Labels.SUCCESS withValue true,
                    EntityChangedEventHandlerAttemptsMetric.Labels.ATTEMPTS withValue currentAttempt(),
                )
            }

            return JobRun.done()
        } catch (t: Throwable) {
            EntityChangedEventHandlerFailuresMetric.increment(
                EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue job.entityTableName,
                EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue Outcome.RETRY,
                EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue Reason.UNKNOWN_ERROR,
            )
            throw t
        }
    }

    override fun onDeadLettered(
        job: EntityChangedEventJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        val productArea = getProductArea(job)
        if (productArea != null) {
            LoggingMdc.patchLoggingContext(productArea)
            tracer.activeSpan()?.setProductArea(productArea)
        }

        val reason = inferReason(jobRun.message)
        val attempt = currentAttempt()

        EntityChangedEventHandlerFailuresMetric.increment(
            EntityChangedEventHandlerFailuresMetric.Labels.ENTITY_TABLE withValue job.entityTableName,
            EntityChangedEventHandlerFailuresMetric.Labels.OUTCOME withValue Outcome.DLQ,
            EntityChangedEventHandlerFailuresMetric.Labels.REASON withValue reason,
        )

        val timeSinceChanged = clock.currentTimeMillis() - job.entityChangedAt.millis
        EntityChangedEventHandlerTimeSinceChangedMetric.record(
            timeSinceChanged,
            EntityChangedEventHandlerTimeSinceChangedMetric.Labels.ENTITY_TABLE withValue job.entityTableName,
            EntityChangedEventHandlerTimeSinceChangedMetric.Labels.SUCCESS withValue false,
        )
        EntityChangedEventHandlerAttemptsMetric.increment(
            EntityChangedEventHandlerAttemptsMetric.Labels.ENTITY_TABLE withValue job.entityTableName,
            EntityChangedEventHandlerAttemptsMetric.Labels.SUCCESS withValue false,
            EntityChangedEventHandlerAttemptsMetric.Labels.ATTEMPTS withValue attempt,
        )

        logger.warn(
            "EntityChangedEventJob dead-lettered",
            buildMap {
                put("entity_table", job.entityTableName)
                put("reason", reason.name)
                put("attempt", attempt)
                put("ids", job.entityDescriptors.map { it.id })
                job.sourceDatabaseType?.let { put("source_database_type", it.name) }
                job.sourceCustomTransactorId?.let { put("source_custom_transactor", it.name) }
                jobRun.message?.let { put("message", it) }
            },
            jobRun.cause,
        )

        return super.onDeadLettered(job, jobRun, defaultMetricTags)
    }

    override fun getProductArea(job: EntityChangedEventJob): ProductArea? {
        return jobDatabaseRouter.withSourceDatabase(job) { entityChangedEventLoader.entityClassFor(job, it) }
            ?.kotlin
            ?.findAnnotation<TagProductArea>()
            ?.area
    }

    override fun getIdentifier(job: EntityChangedEventJob): String = job.entityTableName

    private fun <T> withReplicationDatabase(job: EntityChangedEventJob, block: () -> T): T {
        val sourceDatabaseType = job.sourceDatabaseType
        val manager = databaseSelectorActionScopeManager
        if (sourceDatabaseType == null || manager == null) {
            return block()
        }
        return manager.withDatabaseInFreshScope(
            db = sourceDatabaseType,
            config = JobReplicationMarkerConfig,
            block = block,
        )
    }

    private fun currentAttempt(): Byte = MDC.get(JobHandler.TAG_MESSAGE_ATTEMPT)?.toByteOrNull() ?: 1

    private fun inferReason(message: String?): Reason {
        if (message == null) return Reason.UNKNOWN_ERROR
        return when {
            message.startsWith(MESSAGE_VERSION_IN_DB_LESS_THAN_IN_JOB) ->
                Reason.VERSION_IN_DB_LESS_THAN_IN_JOB
            message.startsWith(MESSAGE_ENTITIES_NOT_FOUND) ->
                Reason.ENTITIES_NOT_FOUND
            else -> Reason.UNKNOWN_ERROR
        }
    }

    companion object {
        const val TAG_JOB_ENTITY = "job.entity"
        private const val MESSAGE_VERSION_IN_DB_LESS_THAN_IN_JOB =
            "Publishable entities version in db is less than version in job"
        private const val MESSAGE_ENTITIES_NOT_FOUND = "Could not find any entities"
    }
}
