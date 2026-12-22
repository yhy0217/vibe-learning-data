package com.faire.catalogs.bulk_products.events

import com.faire.catalogs.bulk_products.ProductCsvErrorMigratingEvent
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvError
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
internal class ProductCsvErrorEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogsProductCsvError,
        ProductCsvErrorMigratingEvent,
        Id<DbCatalogsProductCsvError>,
        >() {
    override fun toEntityKey(event: ProductCsvErrorMigratingEvent): Id<DbCatalogsProductCsvError> = Id.of(event.id)

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun groupBatches(
        events: Map<Id<DbCatalogsProductCsvError>, ProductCsvErrorMigratingEvent>,
    ): Iterable<Map<Id<DbCatalogsProductCsvError>, ProductCsvErrorMigratingEvent>> =
        groupOneEntityPerTransaction(events)

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Id<DbCatalogsProductCsvError>>,
    ): Map<Id<DbCatalogsProductCsvError>, DbCatalogsProductCsvError> {
        return entityKeys.chunked(GET_ENTITIES_CHUNK_SIZE)
            .flatMap { chunk -> session.get(DbCatalogsProductCsvError::class, chunk) }
            .associateBy { it.id }
    }

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbCatalogsProductCsvError?,
        event: ProductCsvErrorMigratingEvent,
    ): DbCatalogsProductCsvError? {
        if (dbExistingEntity != null) return null

        return super.createOrUpdateExistingIfRelevant(session, null, event)
    }
}
