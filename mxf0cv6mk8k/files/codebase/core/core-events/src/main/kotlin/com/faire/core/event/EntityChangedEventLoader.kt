package com.faire.core.event

import com.faire.common.filterNotNullValues
import com.faire.core.cache.WireAdapter
import com.faire.core.event.entityset.PublishableTablesKey
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.PersistenceInternal
import com.faire.persistence.PrimaryKeySerializer
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.EVENTS)

data class LoadedEntityChangedEvents(
    val events: List<Event>,
    val missingDescriptors: Collection<EntityDescriptor>,
    val idsWithVersionLessThanVersionInJob: Collection<SerializablePrimaryKey<out DbEntity>>,
)

data class ResolvedEntityDescriptors(
    val descriptorsByPrimaryKey: Map<SerializablePrimaryKey<out DbEntity>, EntityDescriptor>,
    val fallbackToIds: Boolean,
)

@Singleton
@OptIn(PersistenceInternal::class)
class EntityChangedEventLoader @Inject internal constructor(
    private val wireAdapter: WireAdapter,
    private val primaryKeySerializer: PrimaryKeySerializer,
    private val cerGerReplicationFlagAssigner: CerGerReplicationFlagAssigner,
) {
    fun entityClassFor(job: EntityChangedEventJob, transactor: Transactor): Class<out DbEntity>? {
        return transactor.entitySet().mapping(PublishableTablesKey)[job.entityTableName]
    }

    fun resolveDescriptors(
        job: EntityChangedEventJob,
        entityClass: Class<out DbEntity>,
        transactor: Transactor,
    ): ResolvedEntityDescriptors {
        @Suppress("UNCHECKED_CAST")
        val primaryKeyClass = transactor.serializablePrimaryKeyClassResolver().getPrimaryKeyClass(entityClass)
            as Class<out SerializablePrimaryKey<DbEntity>>
        var fallbackToIds = false

        @Suppress("UNCHECKED_CAST")
        val descriptorsByPrimaryKey = try {
            job.entityDescriptors.associateBy { entityDescriptor ->
                primaryKeySerializer.deserialize(primaryKeyClass, entityDescriptor.serializedPrimaryKey)
            }
        } catch (t: Throwable) {
            if (job.entityDescriptors.all { it.migratingKey != null }) {
                try {
                    // See docs for [MigratingId]. We might have enqueued the job from a pod that has opposite Id and MigratingId
                    // annotated fields than this worker.  One of serializedPrimaryKey or migratingKey must be the associated
                    // primary key type for this entity.
                    logger.warn(t, "Failed to deserialize key for ${primaryKeyClass.name}, trying migratingKey")
                    job.entityDescriptors.associateBy { entityDescriptor ->
                        primaryKeySerializer.deserialize(primaryKeyClass, entityDescriptor.migratingKey!!)
                    }
                } catch (e: Throwable) {
                    logger.warn(t, "Failed to deserialize migratingKey for ${primaryKeyClass.name}")
                    fallbackToIds = true
                    job.entityDescriptors.associateBy { it.id!! }
                }
            } else {
                logger.warn(t, "Failed to deserialize key for ${primaryKeyClass.name}")
                fallbackToIds = true
                job.entityDescriptors.associateBy { it.id!! }
            }
        } as Map<SerializablePrimaryKey<out DbEntity>, EntityDescriptor>

        return ResolvedEntityDescriptors(
            descriptorsByPrimaryKey = descriptorsByPrimaryKey,
            fallbackToIds = fallbackToIds,
        )
    }

    fun load(
        session: ReadSession,
        job: EntityChangedEventJob,
        entityClass: Class<out DbEntity>,
        resolved: ResolvedEntityDescriptors,
    ): LoadedEntityChangedEvents {
        val descriptorsByPrimaryKey = resolved.descriptorsByPrimaryKey

        val entitiesByPrimaryKey = if (!resolved.fallbackToIds) {
            descriptorsByPrimaryKey.keys
                .zip(
                    @Suppress("UNCHECKED_CAST")
                    session.getIncludeMissingNulls(
                        clazz = entityClass,
                        primaryKeys = descriptorsByPrimaryKey.keys as Set<SerializablePrimaryKey<DbEntity>>,
                    ),
                )
                .toMap()
                .filterNotNullValues()
        } else {
            session.createCriteria(entityClass)
                .addIn("id", descriptorsByPrimaryKey.keys)
                .list()
                .associateBy { it.id }
        }

        val idsWithVersionLessThanVersionInJob = entitiesByPrimaryKey
            .filter { (primaryKey, entity) ->
                val entityVersion = PublishableEntityAccessors.versionOrNull(entity)
                entityVersion != null && entityVersion < descriptorsByPrimaryKey.getValue(primaryKey).version
            }
            .keys

        if (idsWithVersionLessThanVersionInJob.isNotEmpty()) {
            return LoadedEntityChangedEvents(
                events = listOf(),
                missingDescriptors = listOf(),
                idsWithVersionLessThanVersionInJob = idsWithVersionLessThanVersionInJob,
            )
        }

        val missingDescriptors = if (descriptorsByPrimaryKey.size == entitiesByPrimaryKey.size) {
            listOf()
        } else {
            descriptorsByPrimaryKey
                .filter { (primaryKey, _) -> primaryKey !in entitiesByPrimaryKey.keys }
                .values
        }

        val events = entitiesByPrimaryKey.map { (primaryKey, entity) ->
            val event = checkNotNull(PublishableEntityAccessors.getEventOrNull(entity, wireAdapter)) {
                "Entity ${entity::class.qualifiedName} from table ${job.entityTableName} does not " +
                    "implement a publishable contract"
            }
            cerGerReplicationFlagAssigner.assign(
                event = event,
                performCerReplication = descriptorsByPrimaryKey.getValue(primaryKey).performCerReplication,
                entityClassName = entity::class.qualifiedName,
            )
            event
        }
        return LoadedEntityChangedEvents(
            events = events,
            missingDescriptors = missingDescriptors,
            idsWithVersionLessThanVersionInJob = idsWithVersionLessThanVersionInJob,
        )
    }
}
