package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbTaxonomyAttributeValue.DbLocalizedData
import com.faire.layout.persistence.DbTaxonomyAttributeValue_DbLocalizedDataTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyAttributeValueLocalizedDataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class TaxonomyAttributeValueLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbLocalizedData, TaxonomyAttributeValueLocalizedDataEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyAttributeValueLocalizedDataEvent,
    ): DbLocalizedData? {
        return session.createYawnCriteria(DbTaxonomyAttributeValue_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.localeId, event.localeKey)
            addEq(localizedData.cid.taxonomyAttributeValueToken, event.parentToken)
        }.uniqueResult()
    }
}
