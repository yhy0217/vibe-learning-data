package com.faire.catalogs.replication.events

import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.taxonomy.TaxonomyTypeLocalizedDataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyTypeLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogTaxonomyType.DbLocalizedData, TaxonomyTypeLocalizedDataEvent>() {
    override fun shouldConsume(event: TaxonomyTypeLocalizedDataEvent): Boolean = true

    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyTypeLocalizedDataEvent,
    ): DbCatalogTaxonomyType.DbLocalizedData? {
        return TaxonomyTypeQueries.findLocalizedDataByTokenAndLocaleOrNull(session, event.parentToken, event.localeKey)
    }
}
