package com.faire.core.event

import com.faire.core.logging.Logger
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import org.hibernate.annotations.Immutable

/**
 * Base event consumer for immutable entities, which only creates new entity records and ignores updates.
 *
 * Entity [T] is required to be annotated with @Immutable.
 *
 * @see ReplicatedEntityEventConsumer
 */
abstract class ImmutableReplicatedEntityEventConsumer<T, E>(
    private val logger: Logger,
) : ReplicatedEntityEventConsumer<T, E>()
    where E : VersionedEntityEvent,
          E : Event,
          T : DbReplicatedEntity<E> {
    override fun shouldConsume(event: E): Boolean {
        check(isEntityImmutable()) { "${getEntityClass().simpleName} is not immutable" }
        return super.shouldConsume(event)
    }

    override fun syncDbEntities(session: WriteSession, dbEntity: T, event: E, isUpdate: Boolean) {
        if (isUpdate) {
            logUpdateAttempt(session, dbEntity, event)
            return
        }

        syncEntity(session, dbEntity, event)
    }

    private fun syncEntity(
        session: WriteSession,
        dbEntity: T,
        event: E,
    ) {
        dbEntity.sync(event)
        session.save(dbEntity)
        dbEntity.syncChildEntities(session, event)
    }

    private fun logUpdateAttempt(session: ReadSession, dbEntity: T, event: E) {
        if (wouldChangeState(session, dbEntity, event)) {
            logger.warn(
                message = "Ignoring update attempt for already replicated event",
                metadata = mapOf(
                    "event" to event,
                    "eventType" to event::class.java.simpleName,
                    "consumer" to this::class.java.simpleName,
                ),
            )
        }
    }

    /**
     * Returns a boolean that determines if the event would change the state of the database entity.
     *
     * Implement it if you need to log update attempts that would change the state of the database entity are.
     *
     * @default false
     */
    protected open fun wouldChangeState(session: ReadSession, dbEntity: T, event: E): Boolean = false

    private fun isEntityImmutable(): Boolean {
        return getEntityClass().isAnnotationPresent(Immutable::class.java)
    }

    private fun getEntityClass(): Class<in T> {
        return entityType.rawType
    }
}
