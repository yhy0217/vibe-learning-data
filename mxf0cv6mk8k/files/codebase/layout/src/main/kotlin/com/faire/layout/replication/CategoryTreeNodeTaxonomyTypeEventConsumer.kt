package com.faire.layout.replication

import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbCategoryTreeNodeTaxonomyType
import com.faire.layout.persistence.DbCategoryTreeNodeTaxonomyType.CategoryTreeNodeTaxonomyTypeId
import com.faire.layout.persistence.DbCategoryTreeNodeTaxonomyTypeTable
import com.faire.layout.taxonomy.LayoutTaxonomyTypeCategoryNameFetcher
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.CategoryTreeNodeTaxonomyTypeEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeTaxonomyTypeEventConsumer @Inject constructor(
    private val layoutTaxonomyTypeCategoryNameFetcher: LayoutTaxonomyTypeCategoryNameFetcher,
) : BatchReplicatedEntityEventConsumer<
    DbCategoryTreeNodeTaxonomyType,
    CategoryTreeNodeTaxonomyTypeEvent,
    CategoryTreeNodeTaxonomyTypeId,
    >() {
    override fun toEntityKey(event: CategoryTreeNodeTaxonomyTypeEvent): CategoryTreeNodeTaxonomyTypeId {
        return CategoryTreeNodeTaxonomyTypeId(
            categoryTreeNodeToken = event.categoryTreeNodeToken,
            taxonomyTypeToken = event.taxonomyTypeToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<CategoryTreeNodeTaxonomyTypeId>,
    ): Map<CategoryTreeNodeTaxonomyTypeId, DbCategoryTreeNodeTaxonomyType> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbCategoryTreeNodeTaxonomyTypeTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }

    override fun afterCommit(winners: List<CategoryTreeNodeTaxonomyTypeEvent>) {
        layoutTaxonomyTypeCategoryNameFetcher.invalidateCategoryPathIdentifiers(
            winners.mapToSet { it.taxonomyTypeToken },
        )
    }
}
