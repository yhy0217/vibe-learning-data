package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbTaxonomyAttribute.DbLocalizedData
import com.faire.layout.persistence.DbTaxonomyAttribute_DbLocalizedDataTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyAttributeLocalizedDataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class TaxonomyAttributeLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbLocalizedData, TaxonomyAttributeLocalizedDataEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyAttributeLocalizedDataEvent,
    ): DbLocalizedData? {
        return session.createYawnCriteria(DbTaxonomyAttribute_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.localeId, event.localeKey)
            addEq(localizedData.cid.taxonomyAttributeToken, event.parentToken)
        }.uniqueResult()
    }
}
