package com.faire.catalogs.category_tree.events

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeTaxonomyType
import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.taxonomy.CategoryTreeNodeTaxonomyTypeEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeTaxonomyTypeEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogCategoryTreeNodeTaxonomyType, CategoryTreeNodeTaxonomyTypeEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: CategoryTreeNodeTaxonomyTypeEvent,
    ): DbCatalogCategoryTreeNodeTaxonomyType? {
        return CatalogCategoryQueries.getCatalogCategoryTreeNodeTaxonomyTypeOrNull(
            session = session,
            categoryTreeNodeToken = event.categoryTreeNodeToken,
            taxonomyTypeToken = event.taxonomyTypeToken,
        )
    }
}
