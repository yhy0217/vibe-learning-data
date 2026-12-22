package com.faire.catalogs.replication.events

import com.faire.brand.BrandCatalogLocaleEvent
import com.faire.catalogs.persistence.queries.BrandCatalogLocaleQueries
import com.faire.catalogs.persistence.replicated.entities.DbBrandCatalogLocale
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class BrandCatalogLocaleEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbBrandCatalogLocale, BrandCatalogLocaleEvent>() {
    override fun getEntityOrNull(session: ReadSession, event: BrandCatalogLocaleEvent): DbBrandCatalogLocale? {
        return BrandCatalogLocaleQueries.getBrandCatalogLocaleOrNull(session, event.brandToken, event.localeKey)
    }
}
