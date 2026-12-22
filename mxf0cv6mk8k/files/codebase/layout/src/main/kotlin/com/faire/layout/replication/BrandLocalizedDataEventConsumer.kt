package com.faire.layout.replication

import com.faire.brand.BrandLocalizedDataEvent
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrand_DbLocalizedDataTable
import com.faire.layout.persistence.LocalizedBrandDataProvider
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandLocalizedDataEventConsumer @Inject constructor(
    private val localizedBrandDataProvider: LocalizedBrandDataProvider,
) : ReplicatedEntityEventConsumer<DbBrand.DbLocalizedData, BrandLocalizedDataEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: BrandLocalizedDataEvent,
    ): DbBrand.DbLocalizedData? {
        return session.createYawnCriteria(DbBrand_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.brandToken, event.parentToken)
            addEq(localizedData.cid.localeId, event.localeKey)
        }.uniqueResult()
    }

    override fun consume(event: BrandLocalizedDataEvent) {
        super.consume(event)
        localizedBrandDataProvider.invalidate(event.parentToken, event.localeKey)
    }
}
