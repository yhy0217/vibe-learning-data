@file:TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)

package com.faire.catalogs.bulk_products.jobs

import com.faire.brand.InternalBulkImportExportEmailClient
import com.faire.brand.internal_service.InternalSendCollectionBulkAddProductsExportCompleteEmailRequest
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunkTable
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchStatusResolver
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKind
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
import com.faire.catalogs.bulk_products.service.BulkProductExportItemState
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.common.UrlFactory
import com.faire.common.getTimestamp
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.email.proto.EmailData
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.external.DbBatchOperationItem
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.rfc3339.Timestamp
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

@Singleton
internal class ExportCatalogChunkJobStateTransitioner @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val transactor: Transactor,
    private val clock: Clock,
    private val internalBulkImportExportEmailClient: InternalBulkImportExportEmailClient,
) {

    fun completeChunk(bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>) {
        finishChunk(bulkProductExportChunkId, isSuccess = true)
    }

    fun failChunk(bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>) {
        finishChunk(bulkProductExportChunkId, isSuccess = false)
    }

    fun failChunkAndAbortExport(bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>) {
        val (batchOperationToken, isExportComplete) = transactor.callPrimary { session ->
            val (dbBatchOperation, isExportComplete) = completeChunk(session, bulkProductExportChunkId, isSuccess = false)
            dbBatchOperation.token to isExportComplete
        }
        if (isExportComplete) return

        // If export isn't complete, but one chunk failed, pre-emptively fail the remaining items as to not waste time
        // processing them since there is no value in a partial export.
        abortExport(batchOperationToken)
    }

    fun abortExport(batchOperationToken: Token<BATCH_OPERATION>) {
        val exportCompleteEmail = transactor.callPrimary { session ->
            val dbBatchOperationItems = BatchOperationItemQueries.findPendingItemsByOperationToken(
                session,
                batchOperationToken,
            )

            // Return early if export already complete
            if (dbBatchOperationItems.isEmpty()) return@callPrimary null

            for (dbBatchOperationItem in dbBatchOperationItems) {
                dbBatchOperationItem.fail(clock, "Failed pre-emptively due to other failure")
                session.update(dbBatchOperationItem)
            }

            // Send email now that export is finished
            val dbBatchOperationItem = dbBatchOperationItems.first()
            buildExportCompleteEmail(
                session,
                dbBatchOperationItem.batchOperation,
                BulkProductExportChunkKindResolver.resolveKind(dbBatchOperationItem.itemToken),
            )
        } ?: return
        sendExportCompleteEmail(exportCompleteEmail)
    }

    private fun finishChunk(bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>, isSuccess: Boolean) {
        val exportCompleteEmail = transactor.callPrimary { session ->
            val (dbBatchOperation, isExportComplete, kind) = completeChunk(session, bulkProductExportChunkId, isSuccess)
            if (isExportComplete) {
                buildExportCompleteEmail(session, dbBatchOperation, kind)
            } else {
                null
            }
        } ?: return
        sendExportCompleteEmail(exportCompleteEmail)
    }

    /**
     * Complete chunk and return whether export is now complete.
     */
    private fun completeChunk(
        session: WriteSession,
        bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>,
        isSuccess: Boolean,
    ): ChunkCompletion {
        val dbBulkProductExportChunk = CatalogsBulkProductExportChunkQueries.findById(session, bulkProductExportChunkId)
        val dbBatchOperationItem = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
            session,
            batchOperationToken = dbBulkProductExportChunk.batchOperationToken,
            itemToken = dbBulkProductExportChunk.batchOperationItemToken,
        )

        // Complete the batch operation item
        if (isSuccess) {
            val chunkDownloadUrl = urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = false, alwaysIncludeLoginToken = false)
                .catalogsBrandDownloadCatalogChunk(
                    dbBulkProductExportChunk.brandToken,
                    dbBulkProductExportChunk.batchOperationToken,
                    dbBulkProductExportChunk.chunkNumber,
                )

            dbBatchOperationItem.complete(clock, chunkDownloadUrl)
        } else {
            dbBatchOperationItem.fail(clock, "Job retry limit exceeded")
        }
        session.update(dbBatchOperationItem)

        val dbBatchOperation = dbBatchOperationItem.batchOperation
        return ChunkCompletion(
            dbBatchOperation = dbBatchOperation,
            isExportComplete = !BatchOperationItemQueries.areBatchOperationItemsIncomplete(session, dbBatchOperation.token),
            kind = BulkProductExportChunkKindResolver.resolveKind(dbBulkProductExportChunk.batchOperationItemToken),
        )
    }

    private fun buildExportCompleteEmail(
        session: ReadSession,
        dbBatchOperation: DbBatchOperation,
        kind: BulkProductExportChunkKind,
    ): ExportCompleteEmail {
        return when (kind) {
            BulkProductExportChunkKind.CATALOG -> buildLargeCatalogExportEmail(session, dbBatchOperation)
            BulkProductExportChunkKind.ANNOTATED_FILE -> buildAnnotatedFileExportEmail(session, dbBatchOperation)
            BulkProductExportChunkKind.COLLECTION_BULK_ADD_PRODUCTS ->
                buildCollectionBulkAddProductsExportEmail(session, dbBatchOperation)
        }
    }

    private fun buildLargeCatalogExportEmail(
        session: ReadSession,
        dbBatchOperation: DbBatchOperation,
    ): ExportCompleteEmail.LargeCatalog {
        val (dbExportChunks, dbBatchOperationItems) = findChunksAndItems(session, dbBatchOperation)
        val expiresAt = BulkProductExportBatchStatusResolver.resolveExpiresAt(
            dbBatchOperationItems.values.map { BulkProductExportItemState(it) },
        )
        return ExportCompleteEmail.LargeCatalog(
            EmailData.LargeCatalogExport(
                batchOperationToken = dbBatchOperation.token.id,
                brandToken = dbExportChunks.last().brandToken.id,
                userToken = dbBatchOperation.userToken.id,
                chunks = dbExportChunks.map { dbExportChunk ->
                    EmailData.LargeCatalogExport.ExportChunk(
                        chunkNumber = dbExportChunk.chunkNumber,
                        startingKey = dbExportChunk.startingKey,
                        endingKey = dbExportChunk.endingKey,
                        downloadUrl = dbBatchOperationItems[dbExportChunk.batchOperationItemToken]?.resultUrl?.toString(),
                    )
                },
                expiresAt = expiresAt?.getTimestamp(),
            ),
        )
    }

    private fun buildAnnotatedFileExportEmail(
        session: ReadSession,
        dbBatchOperation: DbBatchOperation,
    ): ExportCompleteEmail.AnnotatedFile {
        val dbBulkProductExportChunk = CatalogsBulkProductExportChunkQueries.singleByBatchOperationToken(
            session,
            dbBatchOperation.token,
        )
        val dbBatchOperationItem = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
            session,
            batchOperationToken = dbBatchOperation.token,
            itemToken = dbBulkProductExportChunk.batchOperationItemToken,
        )
        return ExportCompleteEmail.AnnotatedFile(
            batchOperationToken = dbBatchOperation.token,
            brandToken = dbBulkProductExportChunk.brandToken,
            userToken = dbBatchOperation.userToken,
            bulkProductImportRunToken = checkNotNull(
                BulkProductExportChunkKindResolver.annotatedFileRunToken(dbBulkProductExportChunk.batchOperationItemToken),
            ),
            downloadUrl = dbBatchOperationItem.resultUrl,
        )
    }

    private fun buildCollectionBulkAddProductsExportEmail(
        session: ReadSession,
        dbBatchOperation: DbBatchOperation,
    ): ExportCompleteEmail.CollectionBulkAddProducts {
        val (dbExportChunks, dbBatchOperationItems) = findChunksAndItems(session, dbBatchOperation)
        return ExportCompleteEmail.CollectionBulkAddProducts(
            batchOperationToken = dbBatchOperation.token,
            brandToken = dbExportChunks.last().brandToken,
            userToken = dbBatchOperation.userToken,
            expiresAt = BulkProductExportBatchStatusResolver.resolveExpiresAt(
                dbBatchOperationItems.values.map { BulkProductExportItemState(it) },
            )?.getTimestamp(),
            downloadFiles = dbExportChunks.map { dbExportChunk ->
                InternalSendCollectionBulkAddProductsExportCompleteEmailRequest.DownloadFile(
                    fileName = BulkProductExportChunkKindResolver.resolveFileName(
                        dbExportChunk.batchOperationItemToken,
                        dbExportChunk.chunkNumber,
                    ),
                    downloadUrl = dbBatchOperationItems[dbExportChunk.batchOperationItemToken]?.resultUrl?.toString(),
                    firstProductName = dbExportChunk.startingKey,
                    lastProductName = dbExportChunk.endingKey,
                )
            },
        )
    }

    private fun findChunksAndItems(
        session: ReadSession,
        dbBatchOperation: DbBatchOperation,
    ): Pair<List<DbCatalogsBulkProductExportChunk>, Map<String, DbBatchOperationItem>> {
        val dbExportChunks = session.createYawnCriteria(DbCatalogsBulkProductExportChunkTable) { chunks ->
            addEq(chunks.batchOperationToken, dbBatchOperation.token)
            orderAsc(chunks.chunkNumber)
        }.list()
        val dbBatchOperationItems = BatchOperationItemQueries.findByBatchOperationAndItemTokens(
            session = session,
            batchOperationToken = dbBatchOperation.token,
            itemTokens = dbExportChunks.map { it.batchOperationItemToken },
        )
        return dbExportChunks to dbBatchOperationItems
    }

    private fun sendExportCompleteEmail(exportCompleteEmail: ExportCompleteEmail) {
        when (exportCompleteEmail) {
            is ExportCompleteEmail.LargeCatalog ->
                internalBulkImportExportEmailClient.sendLargeCatalogExportCompleteEmail(exportCompleteEmail.emailData)
            is ExportCompleteEmail.AnnotatedFile -> internalBulkImportExportEmailClient.sendAnnotatedFileExportCompleteEmail(
                batchOperationToken = exportCompleteEmail.batchOperationToken,
                brandToken = exportCompleteEmail.brandToken,
                userToken = exportCompleteEmail.userToken,
                bulkProductImportRunToken = exportCompleteEmail.bulkProductImportRunToken,
                downloadUrl = exportCompleteEmail.downloadUrl,
            )
            is ExportCompleteEmail.CollectionBulkAddProducts ->
                internalBulkImportExportEmailClient.sendCollectionBulkAddProductsExportCompleteEmail(
                    batchOperationToken = exportCompleteEmail.batchOperationToken,
                    brandToken = exportCompleteEmail.brandToken,
                    userToken = exportCompleteEmail.userToken,
                    expiresAt = exportCompleteEmail.expiresAt,
                    downloadFiles = exportCompleteEmail.downloadFiles,
                )
        }
    }

    private sealed interface ExportCompleteEmail {
        data class LargeCatalog(val emailData: EmailData.LargeCatalogExport) : ExportCompleteEmail

        data class AnnotatedFile(
            val batchOperationToken: Token<BATCH_OPERATION>,
            val brandToken: Token<BRAND>,
            val userToken: Token<USER>,
            val bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
            val downloadUrl: HttpUrl?,
        ) : ExportCompleteEmail

        data class CollectionBulkAddProducts(
            val batchOperationToken: Token<BATCH_OPERATION>,
            val brandToken: Token<BRAND>,
            val userToken: Token<USER>,
            val expiresAt: Timestamp?,
            val downloadFiles: List<InternalSendCollectionBulkAddProductsExportCompleteEmailRequest.DownloadFile>,
        ) : ExportCompleteEmail
    }

    private data class ChunkCompletion(
        val dbBatchOperation: DbBatchOperation,
        val isExportComplete: Boolean,
        val kind: BulkProductExportChunkKind,
    )
}
