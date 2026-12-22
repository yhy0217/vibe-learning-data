package com.faire.layout.replication

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val LAYOUT_PRODUCT_EVENT_CONSUMPTION_BATCH_SIZE = 50

@Singleton
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbProduct, ProductEvent, PRODUCT>() {
    override fun groupBatches(events: Map<Token<PRODUCT>, ProductEvent>): Iterable<Map<Token<PRODUCT>, ProductEvent>> {
        // Order events to keep better database transaction performance batched across the same brand and product
        return events.values
            .sortedWith(compareBy<ProductEvent> { it.brandToken }.thenBy { it.token }.thenBy { it.version })
            // Chunk into batches to reduce amount of database operations per transaction
            .chunked(LAYOUT_PRODUCT_EVENT_CONSUMPTION_BATCH_SIZE) { chunk ->
                chunk.associateBy { it.token }
            }
    }

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbProduct?,
        event: ProductEvent,
    ): DbProduct? {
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
