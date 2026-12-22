package com.faire.catalogs.persistence.taxonomy.events

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValueTable
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyTypeAttributeValueEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyTypeAttributeValueEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogTaxonomyTypeAttributeValue, TaxonomyTypeAttributeValueEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyTypeAttributeValueEvent,
    ): DbCatalogTaxonomyTypeAttributeValue? {
        return session.createYawnCriteria(DbCatalogTaxonomyTypeAttributeValueTable) { attributeValues ->
            addEq(attributeValues.taxonomyTypeToken, event.taxonomyTypeToken)
            addEq(attributeValues.taxonomyAttributeToken, event.taxonomyAttributeToken)
            if (event.taxonomyAttributeValueToken != null) {
                addEq(attributeValues.taxonomyAttributeValueToken, event.taxonomyAttributeValueToken!!)
            } else {
                addIsNull(attributeValues.taxonomyAttributeValueToken)
            }
        }.uniqueResult()
    }
}
