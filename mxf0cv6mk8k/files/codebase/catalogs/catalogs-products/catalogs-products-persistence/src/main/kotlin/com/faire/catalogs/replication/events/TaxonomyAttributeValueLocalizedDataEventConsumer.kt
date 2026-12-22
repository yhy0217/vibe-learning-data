package com.faire.catalogs.replication.events

import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.taxonomy.TaxonomyAttributeValueLocalizedDataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyAttributeValueLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<
        DbCatalogTaxonomyAttributeValue.DbLocalizedData,
        TaxonomyAttributeValueLocalizedDataEvent,
        >() {
    override fun shouldConsume(event: TaxonomyAttributeValueLocalizedDataEvent): Boolean = true

    override fun getEntityOrNull(
        session: ReadSession,
        event: TaxonomyAttributeValueLocalizedDataEvent,
    ): DbCatalogTaxonomyAttributeValue.DbLocalizedData? {
        return TaxonomyAttributeValueQueries.findLocalizedDataByTokenAndLocaleOrNull(
            session,
            event.parentToken,
            event.localeKey,
        )
    }
}
