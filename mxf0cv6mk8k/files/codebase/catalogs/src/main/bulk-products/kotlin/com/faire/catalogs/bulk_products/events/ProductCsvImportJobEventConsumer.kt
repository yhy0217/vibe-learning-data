package com.faire.catalogs.bulk_products.events

import com.faire.catalogs.bulk_products.ProductCsvImportJobMigratingEvent
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.catalogs.persistence.entities.DbCatalogProduct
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
internal class ProductCsvImportJobEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogsProductCsvImportJob,
        ProductCsvImportJobMigratingEvent,
        Id<DbCatalogsProductCsvImportJob>,
        >() {
    override fun toEntityKey(event: ProductCsvImportJobMigratingEvent): Id<DbCatalogsProductCsvImportJob> =
        Id.of(event.id)

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun groupBatches(
        events: Map<Id<DbCatalogsProductCsvImportJob>, ProductCsvImportJobMigratingEvent>,
    ): Iterable<Map<Id<DbCatalogsProductCsvImportJob>, ProductCsvImportJobMigratingEvent>> =
        groupOneEntityPerTransaction(events)

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Id<DbCatalogsProductCsvImportJob>>,
    ): Map<Id<DbCatalogsProductCsvImportJob>, DbCatalogsProductCsvImportJob> {
        return entityKeys.chunked(GET_ENTITIES_CHUNK_SIZE)
            .flatMap { chunk -> session.get(DbCatalogsProductCsvImportJob::class, chunk) }
            .associateBy { it.id }
    }

    override fun onCreatedOrUpdatedEntity(
        session: WriteSession,
        dbEntity: DbCatalogsProductCsvImportJob,
        event: ProductCsvImportJobMigratingEvent,
    ) {
        dbEntity.productId = event.productToken?.let { productToken ->
            checkNotNull(session.getByToken(DbCatalogProduct::class, productToken)) {
                "Product $productToken must be replicated before product CSV import job ${event.id}"
            }.id
        }
    }
}
