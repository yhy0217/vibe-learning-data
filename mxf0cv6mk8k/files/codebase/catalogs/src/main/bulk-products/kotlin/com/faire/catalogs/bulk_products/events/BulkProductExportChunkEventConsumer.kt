package com.faire.catalogs.bulk_products.events

import com.faire.catalogs.bulk_products.BulkProductExportChunkMigratingEvent
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val GET_ENTITIES_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductExportChunkEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogsBulkProductExportChunk,
        BulkProductExportChunkMigratingEvent,
        Id<DbCatalogsBulkProductExportChunk>,
        >() {
    override fun toEntityKey(event: BulkProductExportChunkMigratingEvent): Id<DbCatalogsBulkProductExportChunk> =
        Id.of(event.id)

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Id<DbCatalogsBulkProductExportChunk>>,
    ): Map<Id<DbCatalogsBulkProductExportChunk>, DbCatalogsBulkProductExportChunk> {
        return entityKeys.chunked(GET_ENTITIES_CHUNK_SIZE)
            .flatMap { chunk -> CatalogsBulkProductExportChunkQueries.findByIds(session, chunk) }
            .associateBy { it.id }
    }

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbCatalogsBulkProductExportChunk?,
        event: BulkProductExportChunkMigratingEvent,
    ): DbCatalogsBulkProductExportChunk? {
        if (dbExistingEntity != null) return null

        return super.createOrUpdateExistingIfRelevant(session, null, event)
    }
}
