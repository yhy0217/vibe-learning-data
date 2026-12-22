package com.faire.catalogs.bulk_products.events

import com.faire.catalogs.bulk_products.ProductCsvImportJobStatusMigratingEvent
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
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
internal class ProductCsvImportJobStatusEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogsProductCsvImportJobStatus,
        ProductCsvImportJobStatusMigratingEvent,
        Id<DbCatalogsProductCsvImportJobStatus>,
        >() {
    override fun toEntityKey(event: ProductCsvImportJobStatusMigratingEvent): Id<DbCatalogsProductCsvImportJobStatus> =
        Id.of(event.id)

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun groupBatches(
        events: Map<Id<DbCatalogsProductCsvImportJobStatus>, ProductCsvImportJobStatusMigratingEvent>,
    ): Iterable<Map<Id<DbCatalogsProductCsvImportJobStatus>, ProductCsvImportJobStatusMigratingEvent>> =
        groupOneEntityPerTransaction(events)

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Id<DbCatalogsProductCsvImportJobStatus>>,
    ): Map<Id<DbCatalogsProductCsvImportJobStatus>, DbCatalogsProductCsvImportJobStatus> {
        return entityKeys.chunked(GET_ENTITIES_CHUNK_SIZE)
            .flatMap { chunk -> session.get(DbCatalogsProductCsvImportJobStatus::class, chunk) }
            .associateBy { it.id }
    }
}
