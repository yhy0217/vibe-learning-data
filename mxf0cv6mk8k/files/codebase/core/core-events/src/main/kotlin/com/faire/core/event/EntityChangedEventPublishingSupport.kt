package com.faire.core.event

import com.faire.backfila.client.RunningInBackfillIndicator
import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.event.entityset.PublishableEntityMetadata
import com.faire.core.event.entityset.PublishableMetadataKey
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.PrimaryKeySerializer
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.persister.entity.EntityPersister
import kotlin.reflect.KClass

private val logger = Logger.getLogger(ProductArea.EVENTS)

data class PreparedEntityChangedEvent(
    val job: EntityChangedEventJob,
    val entityClass: KClass<out DbEntity>,
    val primaryKey: SerializablePrimaryKey<*>,
) {
    val performCerReplication: Boolean?
        get() = job.entityDescriptors.single().performCerReplication
}

interface EntityChangedEventPublishingSupport {
    fun build(
        session: WriteSession,
        entity: DbEntity,
        persister: EntityPersister,
        state: Array<*>,
        transactor: Transactor,
        performCerReplication: Boolean? = null,
    ): PreparedEntityChangedEvent?

    fun publish(
        session: WriteSession,
        prepared: PreparedEntityChangedEvent,
        transactor: Transactor,
    )
}

@Singleton
internal class RealEntityChangedEventPublishingSupport @Inject constructor(
    private val clock: Clock,
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val env: Env,
    private val prePublishEventFilter: PublishableEntitiesPrePublishEventFilterHelper,
    private val wireAdapter: Provider<WireAdapter>,
    private val eventPublisher: Provider<EventPublisher>,
    private val primaryKeySerializer: PrimaryKeySerializer,
    private val settingsProvider: Provider<Settings>,
    private val cerGerReplicationFlagAssigner: CerGerReplicationFlagAssigner,
) : EntityChangedEventPublishingSupport {
    override fun build(
        session: WriteSession,
        entity: DbEntity,
        persister: EntityPersister,
        state: Array<*>,
        transactor: Transactor,
        performCerReplication: Boolean?,
    ): PreparedEntityChangedEvent? {
        if (!PublishableEntityAccessors.isPublishableContract(entity.javaClass)) {
            return null
        }
        if (!prePublishEventFilter.allowPublish(entity as PrePublishEventFilterSubject)) {
            return null
        }

        val entityVersion = PublishableEntityAccessors.versionOrNull(entity) ?: return null
        val primaryKey = session.getSerializablePrimaryKey(entity)

        @Suppress("UNCHECKED_CAST")
        val entityClass = entity::class as KClass<out DbEntity>
        val info = metadataFor(transactor, entityClass)
        val migratingKey = info.getMigratingIdValue(entity)

        val version = selectCommittedVersion(
            entityVersion = entityVersion,
            persister = persister,
            state = state,
            tableName = info.tableName,
        )

        return PreparedEntityChangedEvent(
            job = EntityChangedEventJob(
                entityDescriptors = setOf(
                    EntityDescriptor(
                        id = entity.id,
                        version = version,
                        serializedPrimaryKey = primaryKeySerializer.serialize(primaryKey),
                        migratingKey = migratingKey?.let { primaryKeySerializer.serialize(it) },
                        performCerReplication = performCerReplication,
                    ),
                ),
                entityTableName = info.tableName,
                entityChangedAt = clock.currentDateTime(),
                sourceDatabaseType = session.databaseType,
                sourceCustomTransactorId = session.customTransactorId,
            ),
            entityClass = entityClass,
            primaryKey = primaryKey,
        )
    }

    override fun publish(
        session: WriteSession,
        prepared: PreparedEntityChangedEvent,
        transactor: Transactor,
    ) {
        if (!env.isDevOrSandbox && !RunningInBackfillIndicator.inBackfill()) {
            jobPublisherProvider.get().publish(prepared.job)
            return
        }

        // In E2E, we want entity changes to get replicated to all services as soon as possible, to prevent flakiness.
        //
        // Backfills are already async and retryable, so publish events directly.
        // This prevents a backlog of entity change jobs competing with production traffic.
        // It also throttles the backfill directly in case of event stream ratelimiting.
        session.addPostCommitTask(PostCommitTaskClassification.ENTITY_CHANGED_EVENT) {
            // This part is running outside the transaction. The entity might have been refreshed by any number of other
            // transactions/updates by the time this actually executes, so grab a refreshed version of it to emit. That
            // means the version might increase by more than one, but it'll be guaranteed to map to something that exists in
            // the database at the time this event was emitted.
            val event = transactor.callPrimaryReadOnly { readSession ->
                val dbEntity = readSession.get(prepared.entityClass, prepared.primaryKey)
                    ?: return@callPrimaryReadOnly null
                val entityEvent = checkNotNull(
                    PublishableEntityAccessors.getEventOrNull(dbEntity, wireAdapter.get()),
                ) {
                    "Reloaded entity ${prepared.entityClass.qualifiedName} does not implement a publishable contract"
                }
                cerGerReplicationFlagAssigner.assign(
                    event = entityEvent,
                    performCerReplication = prepared.performCerReplication,
                    entityClassName = prepared.entityClass.qualifiedName,
                )
                entityEvent
            } ?: return@addPostCommitTask

            eventPublisher.get().publish(event)
        }
    }

    private fun metadataFor(
        transactor: Transactor,
        entityClass: KClass<out DbEntity>,
    ): PublishableEntityMetadata {
        return transactor.entitySet().mapping(PublishableMetadataKey).getValue(entityClass)
    }

    private fun selectCommittedVersion(
        entityVersion: Long,
        persister: EntityPersister,
        state: Array<*>,
        tableName: String,
    ): Long {
        // Prefer the version Hibernate committed for this statement (event.state) over the in-memory entity.version,
        // which the cacheable-entity listener can inflate above the committed column when writes coalesce. Gated for a
        // controlled rollout; falls back to entity.version when the toggle is off or the entity is not versioned.
        // `entity` is a Publishable Entity here (checked above), whose `version` is contractually Long, and the committed
        // value lives in `state` at the persister's @Version index. We tolerate (rather than throw on) an unexpected
        // non-Long/null slot, since this listener runs on every publishable write: log it and fall back to the legacy
        // in-memory value. Mirrors how [com.faire.ecl.EntityChangeLogListener] reads version.
        if (!settingsProvider.get().get(EventSettings.PUBLISH_COMMITTED_ENTITY_VERSION) || !persister.isVersioned) {
            return entityVersion
        }

        val committedVersion = state[persister.versionProperty] as? Long
        if (committedVersion == null) {
            logger.warn(
                message = "Versioned publishable entity had no Long version in committed state; " +
                    "falling back to in-memory version",
                metadata = mapOf("entityTable" to tableName),
            )
        }
        return committedVersion ?: entityVersion
    }
}
