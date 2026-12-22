package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbTaxonomyTypeAttributeRelevance
import com.faire.layout.persistence.DbTaxonomyTypeAttributeRelevanceTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyTypeAttributeRelevanceEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class TaxonomyTypeAttributeRelevanceEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbTaxonomyTypeAttributeRelevance, TaxonomyTypeAttributeRelevanceEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyTypeAttributeRelevanceEvent,
    ): DbTaxonomyTypeAttributeRelevance? {
        return session.createYawnCriteria(DbTaxonomyTypeAttributeRelevanceTable) { relevance ->
            addEq(relevance.cid.taxonomyTypeToken, event.taxonomyTypeToken)
            addEq(relevance.cid.taxonomyAttributeToken, event.taxonomyAttributeToken)
        }.uniqueResult()
    }
}
