package com.faire.catalogs.bulk_products.queries

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunkTable
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperationItem
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import org.joda.time.DateTime

object CatalogsBulkProductExportChunkQueries :
    EntityQueries<DbCatalogsBulkProductExportChunk>(DbCatalogsBulkProductExportChunk::class.java) {
    fun findDownload(
        session: ReadSession,
        brandToken: Token<BRAND>,
        batchOperationToken: Token<BATCH_OPERATION>,
        chunkNumber: Int,
    ): ChunkDownload? {
        return session.createYawnProjectedCriteria(DbCatalogsBulkProductExportChunkTable) { chunks ->
            addEq(chunks.batchOperationToken, batchOperationToken)
            addEq(chunks.chunkNumber, chunkNumber)
            addEq(chunks.brandToken, brandToken)
            project(
                CatalogsBulkProductExportChunkQueries_ChunkDownloadProjection.create(
                    documentId = chunks.documentId,
                    batchOperationItemToken = chunks.batchOperationItemToken,
                ),
            )
        }.uniqueResult()
    }

    fun singleByBatchOperationToken(
        session: ReadSession,
        batchOperationToken: Token<BATCH_OPERATION>,
    ): DbCatalogsBulkProductExportChunk {
        return session.createYawnCriteria(DbCatalogsBulkProductExportChunkTable) { chunks ->
            addEq(chunks.batchOperationToken, batchOperationToken)
        }.uniqueResult()!!
    }

    fun findByBrandTokenCreatedAfter(
        session: ReadSession,
        brandToken: Token<BRAND>,
        createdAfter: DateTime,
    ): List<DbCatalogsBulkProductExportChunk> {
        return session.createYawnCriteria(DbCatalogsBulkProductExportChunkTable) { chunks ->
            addEq(chunks.brandToken, brandToken)
            addGe(chunks.createdAt, createdAfter)
            addIsNotNull(chunks.batchOperationToken)
        }.list()
    }

    fun asyncExportInProgressExistsForBrandAndUser(
        session: ReadSession,
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        isItemOfKind: (batchOperationItemToken: String) -> Boolean,
        createdAfter: DateTime? = null,
    ): Boolean {
        val itemKeys = session.createYawnProjectedCriteria(DbCatalogsBulkProductExportChunkTable) { chunks ->
            addEq(chunks.userToken, userToken)
            addEq(chunks.brandToken, brandToken)
            if (createdAfter != null) {
                addGt(chunks.createdAt, createdAfter)
            }
            addIsNotNull(chunks.batchOperationToken)
            orderDesc(chunks.createdAt)
            project(
                CatalogsBulkProductExportChunkQueries_BatchOperationItemKeyProjection.create(
                    batchOperationToken = chunks.batchOperationToken,
                    batchOperationItemToken = chunks.batchOperationItemToken,
                ),
            )
        }.list()
            .filter { key -> isItemOfKind(key.batchOperationItemToken) }
            .map { key ->
                BatchOperationItemQueries.BatchOperationItemKey(
                    batchOperationToken = key.batchOperationToken,
                    batchOperationItemToken = key.batchOperationItemToken,
                )
            }

        return BatchOperationItemQueries.hasItemsInProgress(session, itemKeys, createdAfter)
    }

    /**
     * Unique identifier for a [DbBatchOperationItem]
     */
    @YawnProjection
    data class BatchOperationItemKey(
        val batchOperationToken: Token<BATCH_OPERATION>,
        val batchOperationItemToken: String,
    )

    @YawnProjection
    data class ChunkDownload(
        val documentId: String,
        val batchOperationItemToken: String,
    )
}
