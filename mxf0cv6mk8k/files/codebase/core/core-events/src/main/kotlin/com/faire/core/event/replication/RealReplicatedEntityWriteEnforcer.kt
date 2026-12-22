package com.faire.core.event.replication

import com.faire.common.Tokenized
import com.faire.common.mapToSet
import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.EventSettings
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.multi_services.MigratingEntity
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import com.faire.multi_services.MigratingEntityProductAreaOverride
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.full.findAnnotation

private val JIRA_TICKET_PATTERN = Regex("^\\w{2,3}-\\d+")

/**
 * By itself this enforcer does nothing. Individual services must implement a hibernate listener
 * and call requireWritesFromEventConsumers() to enforce that write to replicated entities are only
 * allowed in event consumers
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class RealReplicatedEntityWriteEnforcer @Inject internal constructor(
    private val replicatedEntityWriteStateContainer: ReplicatedEntityWriteStateContainer,
    private val settingsProvider: Provider<Settings>,
    private val migratingEntityOwnershipCheckers: Provider<Set<MigratingEntityOwnershipChecker>>,
    private val migratingEntityProductAreaOverrides: Provider<Set<MigratingEntityProductAreaOverride>>,
) : ReplicatedEntityWriteEnforcer {
    @Deprecated(
        message = "Do not use unless this block is permanent and provides replication writes.",
        level = DeprecationLevel.WARNING,
    )
    override fun <R> allowReplicatedEntityWrites(block: () -> R): R {
        return replicatedEntityWriteStateContainer.allowReplicatedEntityWrites(block)
    }

    override fun <R> exceptionallyAllowReplicatedEntityWrites(ticket: String, block: () -> R): R {
        require(ticket.trim().matches(JIRA_TICKET_PATTERN)) {
            "Invalid JIRA ticket format: $ticket"
        }

        return replicatedEntityWriteStateContainer.exceptionallyAllowReplicatedEntityWrites(block)
    }

    fun enforceWritesFromEventConsumers(session: ReadSession, entity: DbReplicatedEntity<*>) {
        // we want to allow certain entities to temporarily opt out of this check
        if (entity::class.findAnnotation<ReplicatedEntityWriteEnforcerException>() != null) return

        var entityProductArea = entity::class.findAnnotation<TagProductArea>()?.area ?: ProductArea.EVENTS

        if (entity is DbMigratingReplicatedEntity<*>) {
            val ownershipCheckers = migratingEntityOwnershipCheckers.get()

            if (doAnyCheckersClaimWriteIsAllowed(ownershipCheckers, entity)) return

            entityProductArea = migratingEntityProductAreaOverrides.get()
                .firstNotNullOfOrNull { it.overrideProductAreaForEntity(entity) }
                ?: entityProductArea
        }

        val enforcementState = replicatedEntityWriteStateContainer.getWriteEnforcementState()

        // If we are allowed to write, we return immediately.
        if (enforcementState.allowed) return

        handleThrowingAndLoggingWriteEnforcement(session, entity, entityProductArea, enforcementState.throwException)
    }

    /**
     * Check if any of [ownershipCheckers] can determine that the current service is the source of truth or none know
     * about the entity.
     */
    private fun doAnyCheckersClaimWriteIsAllowed(
        ownershipCheckers: Set<MigratingEntityOwnershipChecker>,
        entity: MigratingEntity,
    ): Boolean {
        val results = ownershipCheckers.mapToSet { it.isSourceForEntity(entity) }

        if (results.isEmpty() || results.all { it == Result.CANNOT_DETERMINE }) return true

        if (results.any { it == Result.IS_SOURCE }) return true

        return false
    }

    private fun handleThrowingAndLoggingWriteEnforcement(
        session: ReadSession,
        entity: DbReplicatedEntity<*>,
        entityProductArea: ProductArea,
        shouldThrow: Boolean,
    ) {
        // We found an entity that we should not be writing to. Log always and throw if necessary.
        val overriddenShouldThrow = shouldThrow &&
            settingsProvider.get().get(EventSettings.THROW_ON_REPLICATED_ENTITY_WRITE)

        val entityClass = entity::class
        val entityToken = (entity as? Tokenized<*>)?.token?.id ?: "unknown"

        // create an exception, very helpful in identifying where the errant write is coming from
        val error = IllegalStateException(
            "Preventing write for replicated entity ${entityClass.qualifiedName} [$entityToken]",
        )

        val metadata = mapOf(
            "faire.product_area" to entityProductArea,
            "faire.entity.class" to (entityClass.qualifiedName ?: ""),
            "faire.entity.token" to entityToken,
        )

        val logger = Logger.getLogger(entityProductArea)

        if (overriddenShouldThrow) {
            logger.error(error, "Preventing write for replicated entity ${entityClass.simpleName} [$entityToken]", metadata)
            throw error
        } else {
            // If we are not throwing, then we have stated we are allowing this write to continue. Use warning messages to
            // avoid generation of more tickets.
            logger.warn(error, "Preventing write for replicated entity ${entityClass.simpleName} [$entityToken]", metadata)
        }
    }
}
