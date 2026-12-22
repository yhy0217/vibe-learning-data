package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbTaxonomyType
import com.faire.layout.persistence.DbTaxonomyType_DbLocalizedDataTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyTypeLocalizedDataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyTypeLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbTaxonomyType.DbLocalizedData, TaxonomyTypeLocalizedDataEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyTypeLocalizedDataEvent,
    ): DbTaxonomyType.DbLocalizedData? {
        return session.createYawnCriteria(DbTaxonomyType_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.localeId, event.localeKey)
            addEq(localizedData.cid.taxonomyTypeToken, event.parentToken)
        }.uniqueResult()
    }
}
