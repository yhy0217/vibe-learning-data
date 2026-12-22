package com.faire.core.event

import com.faire.core.env.ServiceName
import com.faire.core.event.ReplicatedEntityEventConsumer.Companion.hasPendingTranslations
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import java.lang.reflect.Constructor

@DefaultMultiRegionStrategy(MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION)
abstract class RawBatchReplicatedEntityEventConsumer<T, E, K> :
    BatchEventConsumer<E>,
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

    protected abstract fun toEntityKey(event: E): K

    protected abstract fun getEntities(
        session: ReadSession,
        entityKeys: Collection<K>,
    ): Map<K, T>

    protected open fun shouldConsume(event: E): Boolean = !event.hasPendingTranslations()

    override fun consumeBatch(events: List<E>) {
        warmup(events)

        updateEntities(filterEventsToProcess(events))
    }

    protected open fun warmup(events: List<E>) = Unit

    protected open fun updateEntities(events: Map<K, E>) {
        BatchReplicatedEntityUpdater.updateEntities(
            events = events,
            groupBatches = ::groupBatches,
            replicatedEntityWriteEnforcer = replicatedEntityWriteEnforcer,
            transactor = transactor,
            getEntities = ::getEntities,
            createOrUpdateExistingIfRelevant = ::createOrUpdateExistingIfRelevant,
        )
    }

    protected open fun groupBatches(events: Map<K, E>): Iterable<Map<K, E>> = listOf(events)

    protected open fun onCreatedOrUpdatedEntity(session: WriteSession, dbEntity: T, event: E) = Unit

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
        )

    protected fun filterEventsToProcess(events: List<E>): Map<K, E> =
        BatchReplicatedEntityUpdater.collapseEvents(
            events = events,
            shouldConsume = ::shouldConsume,
            serviceName = serviceName,
            toEntityKey = ::toEntityKey,
            pickWinner = { sameKey -> sameKey.maxBy { it.version } },
        ).associateBy(::toEntityKey)
}
