package com.faire.catalogs.bulk_products.events

import com.faire.catalogs.bulk_products.BulkProductImportRunOverviewMigratingEvent
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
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
internal class BulkProductImportRunOverviewEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogsBulkProductImportRunOverview,
        BulkProductImportRunOverviewMigratingEvent,
        Id<DbCatalogsBulkProductImportRunOverview>,
        >() {
    override fun toEntityKey(
        event: BulkProductImportRunOverviewMigratingEvent,
    ): Id<DbCatalogsBulkProductImportRunOverview> = Id.of(event.id)

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Id<DbCatalogsBulkProductImportRunOverview>>,
    ): Map<Id<DbCatalogsBulkProductImportRunOverview>, DbCatalogsBulkProductImportRunOverview> {
        return entityKeys.chunked(GET_ENTITIES_CHUNK_SIZE)
            .flatMap { chunk -> session.get(DbCatalogsBulkProductImportRunOverview::class, chunk) }
            .associateBy { it.id }
    }
}
