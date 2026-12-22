package com.faire.catalogs.category_tree.events

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeQueries
import com.faire.categories.CategoryTreeNodeLocalizedDataEvent
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<
        DbCatalogCategoryTreeNode.DbLocalizedData,
        CategoryTreeNodeLocalizedDataEvent,
        >() {
    override fun shouldConsume(event: CategoryTreeNodeLocalizedDataEvent): Boolean = true

    override fun getEntityOrNull(
        session: ReadSession,
        event: CategoryTreeNodeLocalizedDataEvent,
    ): DbCatalogCategoryTreeNode.DbLocalizedData? {
        return CategoryTreeNodeQueries.findLocalizedDataByTokenAndLocaleOrNull(
            session,
            event.parentToken,
            event.localeKey,
        )
    }
}
