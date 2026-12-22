package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbTaxonomyAttributeFilterableCategory
import com.faire.layout.persistence.DbTaxonomyAttributeFilterableCategory.TaxonomyAttributeFilterableCategoryId
import com.faire.layout.persistence.DbTaxonomyAttributeFilterableCategoryTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyAttributeFilterableCategoryEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

/**
 * Batch consumer for [TaxonomyAttributeFilterableCategoryEvent] in layout service.
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class TaxonomyAttributeFilterableCategoryEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbTaxonomyAttributeFilterableCategory,
        TaxonomyAttributeFilterableCategoryEvent,
        TaxonomyAttributeFilterableCategoryId,
        >() {

    override fun toEntityKey(
        event: TaxonomyAttributeFilterableCategoryEvent,
    ): TaxonomyAttributeFilterableCategoryId {
        return TaxonomyAttributeFilterableCategoryId(
            taxonomyAttributeToken = event.taxonomyAttributeToken,
            categoryTreeNodeToken = event.categoryTreeNodeToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<TaxonomyAttributeFilterableCategoryId>,
    ): Map<TaxonomyAttributeFilterableCategoryId, DbTaxonomyAttributeFilterableCategory> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbTaxonomyAttributeFilterableCategoryTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }
}
