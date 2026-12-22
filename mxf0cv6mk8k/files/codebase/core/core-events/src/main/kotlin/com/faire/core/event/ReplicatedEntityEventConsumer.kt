package com.faire.core.event

import com.faire.common.concurrentMapOf
import com.faire.core.env.ServiceName
import com.faire.core.event.ReplicatedEntityEventConsumer.Companion.hasPendingTranslations
import com.faire.localization.Translation
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import org.jetbrains.annotations.VisibleForTesting
import java.lang.reflect.Constructor
import kotlin.reflect.KClass
import kotlin.reflect.KProperty1
import kotlin.reflect.full.createType
import kotlin.reflect.full.declaredMemberProperties

/**
 * Useful for reducing boilerplate when consuming replicated entity events.
 *
 * Potentially prefer one of the implementing classes if your use case allows.
 */
@DefaultMultiRegionStrategy(MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION)
abstract class ReplicatedEntityEventConsumer<T, E> :
    SingleEventConsumer<E>,
    ReplicatedEntityEventConsumerContracts<T, E>
    where E : VersionedEntityEvent,
          E : Event,
          T : DbReplicatedEntity<E> {
    @Inject
    protected open lateinit var transactor: Transactor

    @Inject
    protected lateinit var entityType: TypeLiteral<T>

    @Inject
    protected lateinit var serviceName: ServiceName

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    private val defaultConstructor: Constructor<in T> by lazy { entityType.getHibernateExpectedNoArgConstructor() }

    override fun consume(event: E) {
        if (!shouldConsume(event)) {
            return
        }

        // If we're the service emitting this event, then we know that we already have this data saved. There's no need to
        // process the event.
        if (isEventEmittedFromThisService(event)) {
            return
        }

        @Suppress("DEPRECATION") // This is expected to be used in the context of entity replication.
        replicatedEntityWriteEnforcer.allowReplicatedEntityWrites {
            transactor.callPrimary { session ->
                val dbExistingEntity = getEntityOrNull(session, event)
                // If the versions match, it's possible we're backfilling data after adding a new column. When this happens the
                // version on the entity hasn't changed so if we check equality the new column won't be populated.
                if (dbExistingEntity == null || event.version >= dbExistingEntity.sourceVersion) {
                    val dbEntity = dbExistingEntity ?: createEntity(session, event)

                    dbEntity.sourceVersion = event.version
                    if (dbEntity is DbMigratingReplicatedEntity<*>) {
                        dbEntity.wasReplicated = true
                    }

                    syncDbEntities(session, dbEntity, event, isUpdate = dbExistingEntity != null)
                }
            }
        }
    }

    /**
     * Subclasses can implement this to filter out events that aren't needed in the service.
     *
     * By default, we want to wait for translations to be in the right language before replicating to another service.
     * Translations in the TRANSLATED or DIRTY state are guaranteed to be in the right language, perhaps just stale.
     *
     * @see [Event.hasPendingTranslations]
     */
    protected open fun shouldConsume(event: E): Boolean = !event.hasPendingTranslations()

    protected abstract fun getEntityOrNull(
        session: ReadSession,
        event: E,
    ): T?

    private fun isEventEmittedFromThisService(event: E): Boolean {
        if (event !is MigratingEvent || event.emittingService == null) {
            return false
        }
        return event.emittingService == serviceName
    }

    protected fun createEntity(session: WriteSession, event: E): T {
        @Suppress("UNCHECKED_CAST")
        val newEntity = defaultConstructor.newInstance() as T
        newEntity.initialize(session, event)
        return newEntity
    }

    /**
     * The default implementation of this method call [DbReplicatedEntity.sync], then save or update the entity,
     * and finally call [DbReplicatedEntity.syncChildEntities].
     *
     * Override this method if you need a different synchronization logic, but ensure the child class calls
     * [WriteSession.save] or [WriteSession.update] for the entity, otherwise the changes won't be persisted.
     */
    protected open fun syncDbEntities(session: WriteSession, dbEntity: T, event: E, isUpdate: Boolean) {
        dbEntity.sync(event)

        if (isUpdate) {
            session.update(dbEntity)
        } else {
            session.save(dbEntity)
        }

        dbEntity.syncChildEntities(session, event)
    }

    companion object {
        private val translationMembersByEvent = concurrentMapOf<KClass<*>, List<KProperty1<*, Translation?>>>()
        private val translationTypes = setOf(
            Translation::class.createType(nullable = false),
            Translation::class.createType(nullable = true),
        )

        @VisibleForTesting
        @Suppress("UNCHECKED_CAST")
        internal fun <E : Event> E.hasPendingTranslations(): Boolean {
            val translationMembers = translationMembersByEvent.getOrPut(this::class) {
                this::class.declaredMemberProperties.asSequence()
                    .filter { it.returnType in translationTypes }
                    .map { (it as KProperty1<E, Translation?>) }
                    .toList()
            }
            return translationMembers.any {
                (it as KProperty1<E, Translation?>).get(this)?.state == Translation.State.PENDING
            }
        }
    }
}
