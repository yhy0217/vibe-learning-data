package com.faire.layout.replication

import com.faire.categories.CategoryTreeNodeLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.CategoryTreeNodeQueries
import com.faire.layout.persistence.DbCategoryTreeNode
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeLocalizedDataEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCategoryTreeNode.DbLocalizedData,
        CategoryTreeNodeLocalizedDataEvent,
        CategoryTreeNodeLocalizedDataEventConsumer.EventKey,
        >() {
    override fun shouldConsume(event: CategoryTreeNodeLocalizedDataEvent): Boolean = true

    override fun toEntityKey(event: CategoryTreeNodeLocalizedDataEvent): EventKey {
        return EventKey(event.parentToken, event.localeKey)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EventKey>,
    ): Map<EventKey, DbCategoryTreeNode.DbLocalizedData> {
        return CategoryTreeNodeQueries.findLocalizedDataByTokenAndLocaleOrNull(
            session,
            entityKeys.mapToSet { it.parentToken to it.localeKey },
        ).mapKeys { (key, _) -> EventKey(key.first, key.second) }
    }

    internal data class EventKey(
        val parentToken: Token<CATEGORY_TREE_NODE>,
        val localeKey: LocaleKey,
    )
}
