package com.faire.core.event

import app.cash.backfila.client.Description
import com.faire.api.requireRequest
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.common.applyIfNotNull
import com.faire.core.cache.WireAdapter
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.WriteSession
import com.faire.persistence.entity_backfill.AbstractConfigurableEntityBackfillParameters
import com.faire.persistence.entity_backfill.ConfigurableEntityBackfill
import jakarta.inject.Inject
import org.jetbrains.annotations.VisibleForTesting
import org.joda.time.DateTime
import javax.persistence.Table
import kotlin.collections.map
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.isSubclassOf

internal class MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters(
    @Description(
        "The fully qualified name of the entity on the source service (e.g. `com.faire.persistence.DbTestEntity`)",
    )
    override val entityClass: String,
    @Description(
        "Optional updated at filter",
    )
    val updatedAt: String? = null,
    @Description(
        "Whether to attempt to emit replication events. When true, events are only emitted if we're source of truth.",
    )
    val shouldEmitEvents: Boolean = false,
) : AbstractConfigurableEntityBackfillParameters(
    entityClass = entityClass,
    entityFilter = null,
    sqlFilter = null,
)

@TagProductArea(ProductArea.CATALOGS_MIGRATION)
@NeverNotify
internal class MakeMigratingPublishableEntityVersionGtSourceVersionBackfill @Inject constructor(
    private val transactor: Transactor,
    private val eventPublisher: EventPublisher,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
) : ConfigurableEntityBackfill<MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters>(transactor) {
    override fun validate(
        config: BaseBackfillConfig<MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters>,
    ): CreateBackfillConfig {
        val clazz = entityClass(config).kotlin
        requireRequest(clazz.isSubclassOf(PublishableEntity::class)) { "${clazz.simpleName} is not a PublishableEntity" }

        if (config.parameters.updatedAt != null) {
            DateTime.parse(config.parameters.updatedAt!!)
        }

        return super.validate(config)
    }

    override fun runBatch(
        keys: List<Id<DbEntity>>,
        config: BackfillConfig<MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters>,
    ) {
        val entityClass = entityClass(config)
        transactor.callPrimary { session ->
            val entities = session.createCriteria(entityClass)
                .addIn("id", keys)
                .list() as List<DbMigratingReplicatedEntity<*>>

            for (entity in entities) {
                val newVersion = entity.sourceVersion + 1

                if (config.dryRun) continue
                forceUpdateVersion(session, entity, newVersion)
            }
        }

        if (!config.parameters.shouldEmitEvents) {
            return
        }

        // publish events
        val events = transactor.callPrimaryReadOnly { session ->
            val entities = session.createCriteria(entityClass)
                .addIn("id", keys)
                .list() as List<PublishableEntity<*>>

            entities.map { it.getEvent(wireAdapter) }
        }

        if (!config.dryRun) {
            eventPublisher.publishBatch(events, clock.currentDateTime())
        }
    }

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters>,
    ): TypedCriteria<DbEntity> {
        return session.createCriteria(entityClass(config))
            .addLtProperty("version", "sourceVersion")
            .applyIfNotNull(config.parameters.updatedAt) {
                addGe("updatedAt", DateTime.parse(config.parameters.updatedAt!!))
            }
    }

    internal companion object {
        @VisibleForTesting
        fun forceUpdateVersion(
            session: WriteSession,
            entity: DbMigratingReplicatedEntity<*>,
            newVersion: Long,
        ) {
            val tableName = entity::class.findAnnotation<Table>()!!.name

            // We know better, hibernate doesn't allow us to muck with versions directly.
            @Suppress("DoNotUseNativeQueries") // :^)
            session.hibernateSession().createNativeQuery(
                """
              UPDATE $tableName
              SET version = :newVersion
              WHERE id = :id
                """.trimIndent(),
            )
                .setParameter("id", entity.id)
                .setParameter("newVersion", newVersion)
                .executeUpdate()
        }
    }
}
