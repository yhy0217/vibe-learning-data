package com.faire.layout.replication

import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.category.ProductCategoryPathIdentifierFetcher
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.apparel.LayoutApparelCategoryProductCache
import com.faire.layout.persistence.DbCategoryTreeNodeProduct
import com.faire.layout.persistence.DbCategoryTreeNodeProduct.CategoryTreeNodeProductId
import com.faire.layout.persistence.DbCategoryTreeNodeProductTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeProductEventConsumer @Inject constructor(
    private val layoutApparelCategoryProductCache: LayoutApparelCategoryProductCache,
    private val productCategoryPathIdentifierFetcher: ProductCategoryPathIdentifierFetcher,
) :
    BatchReplicatedEntityEventConsumer<
        DbCategoryTreeNodeProduct,
        CategoryTreeNodeProductEvent,
        CategoryTreeNodeProductId,
        >() {

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<CategoryTreeNodeProductId>,
    ): Map<CategoryTreeNodeProductId, DbCategoryTreeNodeProduct> {
        return entityKeys
            .chunked(100)
            .flatMap { chunk ->
                session.createYawnCriteria(DbCategoryTreeNodeProductTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }

    override fun toEntityKey(event: CategoryTreeNodeProductEvent): CategoryTreeNodeProductId {
        return CategoryTreeNodeProductId(
            productToken = event.productToken,
            categoryTreeNodeToken = event.categoryTreeNodeToken,
            categoryTreeNodePathIdentifier = event.categoryTreeNodePathIdentifier,
        )
    }

    override fun afterCommit(events: List<CategoryTreeNodeProductEvent>) {
        val tokens = events.mapToSet { it.productToken }
        layoutApparelCategoryProductCache.refreshApparelProductTable(tokens)
        productCategoryPathIdentifierFetcher.invalidateProductCategoryCaches(tokens)
    }
}
