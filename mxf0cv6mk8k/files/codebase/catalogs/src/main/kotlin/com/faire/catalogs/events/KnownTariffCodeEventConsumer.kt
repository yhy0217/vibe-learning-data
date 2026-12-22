package com.faire.catalogs.events

import com.faire.catalogs.persistence.queries.KnownTariffCodeQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogKnownTariffCode
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.international.KnownTariffCodeEvent
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TARIFF_CODES)
internal class KnownTariffCodeEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogKnownTariffCode, KnownTariffCodeEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: KnownTariffCodeEvent,
    ): DbCatalogKnownTariffCode? {
        return KnownTariffCodeQueries.findOrNull(session, event.tariffCode)
    }
}
