package com.faire.layout.replication

import com.faire.categories.navigations.NavigationTreeNodeLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.NAVIGATION_TREE_NODE
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbNavigationTreeNode
import com.faire.layout.persistence.NavigationTreeNodeQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class NavigationTreeNodeLocalizedDataEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbNavigationTreeNode.DbLocalizedData,
        NavigationTreeNodeLocalizedDataEvent,
        NavigationTreeNodeLocalizedDataEventConsumer.EventKey,
        >() {
    override fun shouldConsume(event: NavigationTreeNodeLocalizedDataEvent): Boolean = true

    override fun toEntityKey(event: NavigationTreeNodeLocalizedDataEvent): EventKey {
        return EventKey(event.parentToken, event.localeKey)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EventKey>,
    ): Map<EventKey, DbNavigationTreeNode.DbLocalizedData> {
        return NavigationTreeNodeQueries.findLocalizedDataByTokenAndLocaleOrNull(
            session,
            entityKeys.mapToSet { it.parentToken to it.localeKey },
        ).mapKeys { (key, _) -> EventKey(key.first, key.second) }
    }

    internal data class EventKey(
        val parentToken: Token<NAVIGATION_TREE_NODE>,
        val localeKey: LocaleKey,
    )
}
