@file:TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)

package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id

private val BULK_PRODUCT_EXPORT_CHUNK_EVENTS by eventIdentifier<String, BulkProductExportChunkMigratingEvent>()

private const val DEFAULT_STARTING_KEY = "A"
private const val DEFAULT_ENDING_KEY = "Z"
private const val DEFAULT_CHUNK_NUMBER = 0
private const val DEFAULT_DOCUMENT_ID = "doc-0"

private fun buildBulkProductExportChunkEvent(
    id: Id<DbCatalogsBulkProductExportChunk>,
    batchOperationToken: Token<BATCH_OPERATION>,
    batchOperationItemToken: String,
    brandToken: Token<BRAND>,
    userToken: Token<USER>?,
    startingKey: String,
    endingKey: String,
    chunkNumber: Int,
    documentId: String,
    createdAtMillis: Long,
): BulkProductExportChunkMigratingEvent {
    return BulkProductExportChunkMigratingEvent(
        id = id.longValue().toString(),
        batchOperationToken = batchOperationToken,
        batchOperationItemToken = batchOperationItemToken,
        brandToken = brandToken,
        userToken = userToken,
        startingKey = startingKey,
        endingKey = endingKey,
        chunkNumber = chunkNumber,
        documentId = documentId,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = createdAtMillis,
    )
}

fun ServiceEventFixture.createBulkProductExportChunk(
    id: Id<DbCatalogsBulkProductExportChunk> = Id.generate(),
    batchOperationToken: Token<BATCH_OPERATION> = Token.generate(),
    batchOperationItemToken: String = "$batchOperationToken::0",
    brandToken: Token<BRAND>,
    userToken: Token<USER>? = null,
    startingKey: String = DEFAULT_STARTING_KEY,
    endingKey: String = DEFAULT_ENDING_KEY,
    chunkNumber: Int = DEFAULT_CHUNK_NUMBER,
    documentId: String = DEFAULT_DOCUMENT_ID,
    createdAtMillis: Long = clock.currentTimeMillis(),
): BulkProductExportChunkMigratingEvent {
    return createEvent(BULK_PRODUCT_EXPORT_CHUNK_EVENTS, id.longValue().toString()) {
        buildBulkProductExportChunkEvent(
            id = id,
            batchOperationToken = batchOperationToken,
            batchOperationItemToken = batchOperationItemToken,
            brandToken = brandToken,
            userToken = userToken,
            startingKey = startingKey,
            endingKey = endingKey,
            chunkNumber = chunkNumber,
            documentId = documentId,
            createdAtMillis = createdAtMillis,
        )
    }
}

fun ServiceEventFixture.updateBulkProductExportChunk(
    id: Id<DbCatalogsBulkProductExportChunk>,
    eventModifier: (event: BulkProductExportChunkMigratingEvent) -> BulkProductExportChunkMigratingEvent,
): BulkProductExportChunkMigratingEvent {
    return updateEvent(BULK_PRODUCT_EXPORT_CHUNK_EVENTS, id.longValue().toString(), eventModifier)
}

fun ServiceEventFixture.createBulkProductExportChunksBatch(
    ids: List<Id<DbCatalogsBulkProductExportChunk>>,
    brandToken: Token<BRAND> = Token.generate(),
    eventModifiers: List<(event: BulkProductExportChunkMigratingEvent) -> BulkProductExportChunkMigratingEvent>,
): List<BulkProductExportChunkMigratingEvent> {
    val batchOperationToken = Token.generate<BATCH_OPERATION>()
    val defaultEvent = buildBulkProductExportChunkEvent(
        id = ids.first(),
        batchOperationToken = batchOperationToken,
        batchOperationItemToken = "$batchOperationToken::0",
        brandToken = brandToken,
        userToken = null,
        startingKey = DEFAULT_STARTING_KEY,
        endingKey = DEFAULT_ENDING_KEY,
        chunkNumber = DEFAULT_CHUNK_NUMBER,
        documentId = DEFAULT_DOCUMENT_ID,
        createdAtMillis = clock.currentTimeMillis(),
    )

    val eventProviders = ids.mapIndexed { index, id ->
        val modifier = eventModifiers[index]
        { event: BulkProductExportChunkMigratingEvent ->
            modifier(
                event.copy(
                    id = id.longValue().toString(),
                    batchOperationItemToken = "$batchOperationToken::$index",
                ),
            )
        }
    }

    return createEvents(
        id = BULK_PRODUCT_EXPORT_CHUNK_EVENTS,
        defaultEvent = defaultEvent,
        keyExtractor = { id },
        eventProviders = eventProviders,
    )
}
