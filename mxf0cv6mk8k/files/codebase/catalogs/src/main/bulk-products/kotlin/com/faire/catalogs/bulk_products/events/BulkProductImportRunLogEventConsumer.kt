package com.faire.catalogs.bulk_products.events

import com.faire.catalogs.bulk_products.BulkProductImportRunLogMigratingEvent
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val GET_ENTITIES_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImportRunLogEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogsBulkProductImportRunLog,
        BulkProductImportRunLogMigratingEvent,
        Id<DbCatalogsBulkProductImportRunLog>,
        >() {
    override fun toEntityKey(
        event: BulkProductImportRunLogMigratingEvent,
    ): Id<DbCatalogsBulkProductImportRunLog> = Id.of(event.id)

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Id<DbCatalogsBulkProductImportRunLog>>,
    ): Map<Id<DbCatalogsBulkProductImportRunLog>, DbCatalogsBulkProductImportRunLog> {
        return entityKeys.chunked(GET_ENTITIES_CHUNK_SIZE)
            .flatMap { chunk -> session.get(DbCatalogsBulkProductImportRunLog::class, chunk) }
            .associateBy { it.id }
    }
}
