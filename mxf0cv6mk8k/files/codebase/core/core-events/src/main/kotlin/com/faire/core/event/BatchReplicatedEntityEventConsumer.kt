package com.faire.core.event

import com.faire.core.env.ServiceName
import com.faire.core.event.ReplicatedEntityEventConsumer.Companion.hasPendingTranslations
import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import java.lang.reflect.Constructor
import java.lang.reflect.Modifier

/**
 * Batch version of ReplicatedEntityEventConsumer which processes all the incoming events in one transaction.
 */
@DefaultMultiRegionStrategy(MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION)
abstract class BatchReplicatedEntityEventConsumer<T, E, K> :
    CollapsingBatchEventConsumer<E>(),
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

    private val defaultConstructor: Constructor<T> by lazy { entityType.getHibernateExpectedNoArgConstructor() }

    /**
     * Maps the event to a key that can be used by [getEntities] to uniquely identify the entity to be updated.
     * Events are de-duped by this key, so only the event with the latest version for each key will get consumed.
     */
    protected abstract fun toEntityKey(event: E): K

    protected abstract fun getEntities(
        session: ReadSession,
        entityKeys: Collection<K>,
    ): Map<K, T>

    protected open fun shouldConsume(event: E): Boolean = !event.hasPendingTranslations()

    protected open fun preFilter(events: List<E>): List<E> = events

    protected open fun pickWinner(events: List<E>): E = events.maxBy { it.version }

    final override fun collapse(events: List<E>): List<E> =
        BatchReplicatedEntityUpdater.collapseEvents(
            events = preFilter(events),
            shouldConsume = ::shouldConsume,
            serviceName = serviceName,
            toEntityKey = ::toEntityKey,
            pickWinner = ::pickWinner,
        )

    override fun consumeCollapsed(events: List<E>) {
        warmup(events)
        beforeUpdate(events)
        updateEntities(events.associateBy(::toEntityKey))
        afterCommit(events)
    }

    protected open fun beforeUpdate(winners: List<E>) = Unit

    protected open fun afterCommit(winners: List<E>) = Unit

    /**
     * Provides a mechanism to warm-up consumption for batch of events. This is called immediately within [consumeBatch].
     */
    protected open fun warmup(events: List<E>) = Unit

    /**
     * Perform a grouping of events to batch into a single transaction. By default, all events are grouped into a single
     * transaction.
     *
     * For example, grouping by two brand + product token for `ProductOptionEvent`:
     *
     * ```kotlin
     * override fun groupBatches(events: Map<K, ProductOptionEvent>): Iterable<Map<K, ProductOptionEvent>> {
     *     val eventsByBrandTokenAndProductToken = events.entries.groupBy { (_, ev) -> ev.brandToken to ev.productToken }
     *
     *     return eventsByBrandTokenAndProductToken.entries.asSequence()
     *         .map { (_, events) -> events.associate { it.toPair() } }
     *         .asIterable()
     * }
     * ```
     */
    protected open fun groupBatches(events: Map<K, E>): Iterable<Map<K, E>> = listOf(events)

    /**
     * Groups events so that each entity is written in its own transaction, for use by [groupBatches].
     *
     * This retains the filtering and deduplication benefits of batch consumption while isolating each entity's
     * transaction. This can reduce transaction size and prevent a failure for one entity from rolling back entities
     * that were already processed.
     *
     * This grouping may increase contention when entities share a common parent because separate transactions can
     * repeatedly attempt to lock that parent. Prefer the default whole-batch grouping when related entities are more
     * efficiently written in the same transaction.
     */
    protected fun groupOneEntityPerTransaction(events: Map<K, E>): Iterable<Map<K, E>> {
        return events.entries.asSequence()
            .map { (entityKey, event) -> mapOf(entityKey to event) }
            .asIterable()
    }

    protected open fun onCreatedOrUpdatedEntity(session: WriteSession, dbEntity: T, event: E) {}

    /**
     * Whether [doCreateOrUpdateEntity] calls [WriteSession.update] again after [DbReplicatedEntity.syncChildEntities],
     * so update listeners see the synced child entities. Return false for entities without child entities, where the
     * second call only reruns the same listener work.
     */
    protected open fun shouldUpdateAfterSyncingChildEntities(): Boolean = true

    protected open fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<T>,
        events: Collection<E>,
    ) = Unit

    protected open fun updateEntities(events: Map<K, E>) {
        BatchReplicatedEntityUpdater.updateEntities(
            events = events,
            groupBatches = ::groupBatches,
            replicatedEntityWriteEnforcer = replicatedEntityWriteEnforcer,
            transactor = transactor,
            getEntities = ::getEntities,
            createOrUpdateExistingIfRelevant = ::createOrUpdateExistingIfRelevant,
            onCreatedOrUpdatedEntityBatch = ::onCreatedOrUpdatedEntityBatch,
        )
    }

    protected fun createEntity(session: WriteSession, event: E): T =
        BatchReplicatedEntityUpdater.createEntity(defaultConstructor, session, event)

    protected open fun createOrUpdateExistingIfRelevant(session: WriteSession, dbExistingEntity: T?, event: E): T? =
        BatchReplicatedEntityUpdater.createOrUpdateExistingIfRelevant(
            session = session,
            dbExistingEntity = dbExistingEntity,
            event = event,
            doCreateOrUpdateEntity = ::doCreateOrUpdateEntity,
        )

    protected open fun doCreateOrUpdateEntity(session: WriteSession, dbExistingEntity: T?, event: E): T =
        BatchReplicatedEntityUpdater.doCreateOrUpdateEntity(
            session = session,
            dbExistingEntity = dbExistingEntity,
            event = event,
            createEntity = ::createEntity,
            onCreatedOrUpdatedEntity = ::onCreatedOrUpdatedEntity,
            shouldUpdateAfterSyncingChildEntities = shouldUpdateAfterSyncingChildEntities(),
        )

    protected fun filterEventsToProcess(events: List<E>): Map<K, E> =
        collapse(events).associateBy(::toEntityKey)
}

internal object BatchReplicatedEntityUpdater {
    fun <T, E, K> updateEntities(
        events: Map<K, E>,
        groupBatches: (Map<K, E>) -> Iterable<Map<K, E>>,
        replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer,
        transactor: Transactor,
        getEntities: (ReadSession, Collection<K>) -> Map<K, T>,
        createOrUpdateExistingIfRelevant: (WriteSession, T?, E) -> T?,
        onCreatedOrUpdatedEntityBatch: (WriteSession, Collection<T>, Collection<E>) -> Unit = { _, _, _ -> },
    ) where E : VersionedEntityEvent, E : Event, T : DbReplicatedEntity<E> {
        if (events.isEmpty()) return

        for (group in groupBatches(events)) {
            if (group.isEmpty()) continue

            replicatedEntityWriteEnforcer.allowReplicatedEntityWrites {
                transactor.callPrimary { session ->
                    val existingEntities = getEntities(session, group.keys)

                    val updatedEntities = mutableListOf<T>()

                    for ((entityKey, event) in group) {
                        val dbExistingEntity = existingEntities[entityKey]
                        val updatedEntity = createOrUpdateExistingIfRelevant(session, dbExistingEntity, event) ?: continue

                        updatedEntities.add(updatedEntity)
                    }

                    onCreatedOrUpdatedEntityBatch(session, updatedEntities, group.values)
                }
            }
        }
    }

    fun <T, E> createEntity(
        defaultConstructor: Constructor<T>,
        session: WriteSession,
        event: E,
    ): T where E : VersionedEntityEvent, E : Event, T : DbReplicatedEntity<E> {
        val newEntity = defaultConstructor.newInstance()
        newEntity.initialize(session, event)
        return newEntity
    }

    fun <T, E> createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: T?,
        event: E,
        doCreateOrUpdateEntity: (WriteSession, T?, E) -> T,
    ): T? where E : VersionedEntityEvent, E : Event, T : DbReplicatedEntity<E> {
        // If the versions match, it's possible we're backfilling data after adding a new column. When this happens the
        // version on the entity hasn't changed so if we check equality the new column won't be populated.
        if (dbExistingEntity != null && event.version < dbExistingEntity.sourceVersion) {
            return null
        }

        return doCreateOrUpdateEntity(session, dbExistingEntity, event)
    }

    fun <T, E> doCreateOrUpdateEntity(
        session: WriteSession,
        dbExistingEntity: T?,
        event: E,
        createEntity: (WriteSession, E) -> T,
        onCreatedOrUpdatedEntity: (WriteSession, T, E) -> Unit,
        shouldUpdateAfterSyncingChildEntities: Boolean = true,
    ): T where E : VersionedEntityEvent, E : Event, T : DbReplicatedEntity<E> {
        val dbEntity = dbExistingEntity ?: createEntity(session, event)
        dbEntity.sourceVersion = event.version
        if (dbEntity is DbMigratingReplicatedEntity<*>) {
            dbEntity.wasReplicated = true
        }
        dbEntity.sync(event)

        onCreatedOrUpdatedEntity(session, dbEntity, event)

        if (dbExistingEntity != null) {
            session.update(dbEntity)
        } else {
            session.save(dbEntity)
        }

        dbEntity.syncChildEntities(session, event)

        if (shouldUpdateAfterSyncingChildEntities) {
            session.update(dbEntity)
        }

        return dbEntity
    }

    private fun <E : Event> isEventEmittedFromThisService(event: E, serviceName: ServiceName): Boolean {
        if (event !is MigratingEvent || event.emittingService == null) {
            return false
        }
        return event.emittingService == serviceName
    }

    fun <E, K> collapseEvents(
        events: List<E>,
        shouldConsume: (E) -> Boolean,
        serviceName: ServiceName,
        toEntityKey: (E) -> K,
        pickWinner: (List<E>) -> E,
    ): List<E> where E : VersionedEntityEvent, E : Event =
        events.asSequence()
            .filter(shouldConsume)
            .filterNot { isEventEmittedFromThisService(it, serviceName) }
            .groupBy(toEntityKey)
            .map { (_, sameKey) -> pickWinner(sameKey) }
}

internal fun <T : DbEntity> TypeLiteral<T>.getHibernateExpectedNoArgConstructor(): Constructor<T> {
    val entityClazz = rawType

    // Hibernate "rules" are that entities must have a no-arg, non-private constructor, so this will always be
    // successful.
    //
    // We must use java constructors as Kotlin is platform independent and will not pick up Java's generated default
    // constructors.
    val constructor = entityClazz.declaredConstructors.single { ctor ->
        !Modifier.isPrivate(ctor.modifiers) && ctor.parameters.isEmpty()
    }

    // For protected/internal
    constructor.isAccessible = true

    @Suppress("UNCHECKED_CAST")
    return constructor as Constructor<T>
}
