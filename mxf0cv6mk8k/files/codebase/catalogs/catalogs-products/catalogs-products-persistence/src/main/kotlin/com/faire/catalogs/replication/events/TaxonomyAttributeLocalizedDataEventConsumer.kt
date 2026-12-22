package com.faire.catalogs.replication.events

import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.taxonomy.TaxonomyAttributeLocalizedDataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyAttributeLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogTaxonomyAttribute.DbLocalizedData, TaxonomyAttributeLocalizedDataEvent>() {
    override fun shouldConsume(event: TaxonomyAttributeLocalizedDataEvent): Boolean = true

    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyAttributeLocalizedDataEvent,
    ): DbCatalogTaxonomyAttribute.DbLocalizedData? {
        return TaxonomyAttributeQueries.findLocalizedDataByTokenAndLocaleOrNull(
            session,
            event.parentToken,
            event.localeKey,
        )
    }
}
