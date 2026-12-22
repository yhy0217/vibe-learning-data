package com.faire.prepack

import com.faire.catalogs.prepack.ProductCollectionLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.getAllIfPresent
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PREPACKS)
@Singleton
internal class BatchProductCollectionLocalizedDataEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductCollection.DbLocalizedData,
        ProductCollectionLocalizedDataEvent,
        BatchProductCollectionLocalizedDataEventConsumer.EventKey,
        >() {
    override fun shouldConsume(event: ProductCollectionLocalizedDataEvent): Boolean = true

    override fun toEntityKey(event: ProductCollectionLocalizedDataEvent): EventKey {
        return EventKey(event.parentToken, event.localeKey)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EventKey>,
    ): Map<EventKey, DbBackendProductCollection.DbLocalizedData> {
        return MutableProductCollectionLocalizedDataQueries.getAllByTokenAndLocale(
            session = session,
            keys = entityKeys.mapToSet { it.parentToken to it.localeKey },
        )
            .mapKeys { (key, _) -> EventKey(key.first, key.second) }
    }

    /**
     * Partition the events into those that we have replicated the parents for and those that we haven't.
     */
    override fun groupBatches(
        events: Map<EventKey, ProductCollectionLocalizedDataEvent>,
    ): Iterable<Map<EventKey, ProductCollectionLocalizedDataEvent>> {
        val parentTokens = events.keys.mapToSet { it.parentToken }

        // We use `replica` because this is intended to be a quick filter to try and group. We **expect** we will have
        // misses in look-ups. There is no risk from replication lag as it is just meant to group existing for retry.
        val existingTokens = transactor.callReplicaReadOnly { session ->
            ProductCollectionQueries.filterExistingTokens(session, parentTokens)
        }

        val (existingKeys, notExistingKeys) = events.keys.partition { it.parentToken in existingTokens }

        return listOf(
            // Group the `existingKeys` first so that we can get partial synchronization as they chug through.
            events.getAllIfPresent(existingKeys.toSet()),
            events.getAllIfPresent(notExistingKeys.toSet()),
        )
    }

    internal data class EventKey(
        val parentToken: Token<PREPACK>,
        val localeKey: LocaleKey,
    )
}
