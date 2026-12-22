package com.faire.layout.replication

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductOption
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductOptionEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbProductOption, ProductOptionEvent, PRODUCT_OPTION>() {

    override fun groupBatches(
        events: Map<Token<PRODUCT_OPTION>, ProductOptionEvent>,
    ): Iterable<Map<Token<PRODUCT_OPTION>, ProductOptionEvent>> {
        val eventsByBrandTokenAndProductToken = events.entries.groupBy { (_, ev) -> ev.brandToken to ev.productToken }

        return eventsByBrandTokenAndProductToken.entries.asSequence()
            .map { (_, eventsEntries) -> eventsEntries.associate { it.toPair() } }
            .asIterable()
    }

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbProductOption?,
        event: ProductOptionEvent,
    ): DbProductOption? {
        // Always create new entities
        if (dbExistingEntity == null) {
            return super.createOrUpdateExistingIfRelevant(session, dbExistingEntity, event)
        }

        // Skip if event version is older than sourceVersion (base class check)
        if (event.version < dbExistingEntity.sourceVersion) {
            return null
        }

        // Skip if no relevant changes detected (ignoring sourceVersion)
        if (!dbExistingEntity.hasRelevantChanges(event)) {
            return null
        }

        // Changes detected, proceed with update
        return doCreateOrUpdateEntity(session, dbExistingEntity, event)
    }
}
