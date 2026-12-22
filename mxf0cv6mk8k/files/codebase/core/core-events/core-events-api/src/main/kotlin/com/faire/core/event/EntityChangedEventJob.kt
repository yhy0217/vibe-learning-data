package com.faire.core.event

import com.faire.core.jobqueue.AlwaysRunInTests
import com.faire.core.jobqueue.DatabaseSourcedMqJob
import com.faire.persistence.CustomTransactorId
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializedPrimaryKey
import org.joda.time.DateTime

@AlwaysRunInTests(
    "Service to service events are critical to the system and should always be consumed in tests.",
)
data class EntityChangedEventJob(
    val entityDescriptors: Set<EntityDescriptor>,
    val entityTableName: String,
    val entityChangedAt: DateTime,
    // The database type where the original entity committed to
    override val sourceDatabaseType: DatabaseType? = null,
    override val sourceCustomTransactorId: CustomTransactorId? = null,
) : DatabaseSourcedMqJob

/**
 * Key and version of a changed [PublishableEntity].
 */
data class EntityDescriptor(
    val id: Id<out DbEntity>?,
    val version: Long,
    val serializedPrimaryKey: SerializedPrimaryKey,
    /** Non-null if the entity is using a @MigratingId annotation to migrate to a new key. */
    val migratingKey: SerializedPrimaryKey? = null,
    /**
     * When non-null and the produced event is a [GerCerVersionedEntityEvent], the handler assigns
     * [GerCerVersionedEntityEvent.performCerReplication] from this value before publishing.
     * Null preserves backward compatibility for in-flight jobs serialized before this field existed.
     */
    val performCerReplication: Boolean? = null,
)
