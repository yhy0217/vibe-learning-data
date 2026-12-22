package com.faire.core.event

import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession

interface ReplicatedEntityManager<T, E>
    where E : VersionedEntityEvent,
          T : DbReplicatedEntity<E> {
    fun handleSync(session: WriteSession, entity: T, event: E, isNew: Boolean) {
        val containsRelevantUpdates = containsRelevantFieldUpdates(session, entity, event, isNew)
        entity.sync(event)
        if (isNew) {
            session.save(entity)
        } else {
            session.update(entity)
        }
        entity.syncChildEntities(session, event)

        session.save(entity)

        if (isNew) {
            onPostRelevantInsert(session, entity)
        } else if (containsRelevantUpdates) {
            onPostRelevantUpdate(session, entity)
        }
    }

    private fun containsRelevantFieldUpdates(
        session: ReadSession,
        entity: T,
        event: E,
        isNew: Boolean,
    ): Boolean {
        if (isNew) return true

        return relevantFieldUpdateCheckers.any { it(entity, event) }
    }

    fun onPostRelevantBatchUpdateOrCreate(session: WriteSession, dbEntities: Collection<T>): Unit = Unit

    fun onPostRelevantUpdate(session: WriteSession, entity: T): Unit = Unit

    fun onPostRelevantInsert(session: WriteSession, entity: T): Unit = onPostRelevantUpdate(session, entity)

    val relevantFieldUpdateCheckers: List<(entity: T, event: E) -> Boolean>
        get() = listOf()
}
