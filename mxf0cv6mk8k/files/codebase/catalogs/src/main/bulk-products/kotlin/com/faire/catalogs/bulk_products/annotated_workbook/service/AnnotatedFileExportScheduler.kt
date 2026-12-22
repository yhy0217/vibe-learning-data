@file:TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)

package com.faire.catalogs.bulk_products.annotated_workbook.service

import com.faire.api.ApiException.Companion.tooManyRequests
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.jobs.AnnotatedFileExportJob
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKind
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val ANNOTATED_FILE_CHUNK_NUMBER = 0
private const val NO_PRODUCT_KEY = ""

/**
 * Schedules an emailed annotated-file export in the large catalog export's tables: one batch operation, item and chunk
 * with no product keys. The job is published in the same transaction, so it never runs without its rows.
 */
@Singleton
internal class AnnotatedFileExportScheduler @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val batchOperationFactory: DbBatchOperation.Factory,
    private val dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory,
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore,
    private val jobPublisher: JobPublisher,
) {
    fun schedule(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        request: BulkProductImportRunAnnotatedFileRequest,
    ): Token<BATCH_OPERATION> {
        if (isExportInProgress(brandToken, userToken)) {
            throw tooManyRequests("Another annotated file export is in progress")
        }

        val itemToken = BulkProductExportChunkKindResolver.annotatedFileItemToken(runToken)
        return transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken, itemTokens = setOf(itemToken))
            val dbBulkProductExportChunk = dbBulkProductExportChunkFactory.create(
                session = session,
                batchOperationToken = dbBatchOperation.token,
                batchOperationItemToken = itemToken,
                brandToken = brandToken,
                userToken = userToken,
                startingKey = NO_PRODUCT_KEY,
                endingKey = NO_PRODUCT_KEY,
                chunkNumber = ANNOTATED_FILE_CHUNK_NUMBER,
                documentId = brandExportedCatalogFileStore.getDocumentId(dbBatchOperation.token, ANNOTATED_FILE_CHUNK_NUMBER),
            )
            jobPublisher.publish(
                AnnotatedFileExportJob(
                    bulkProductExportChunkId = dbBulkProductExportChunk.id,
                    brandToken = brandToken,
                    bulkProductImportRunToken = runToken,
                    rowNumbers = request.rowNumbers,
                    issueCodes = request.issueCodes,
                    failedRowsOnly = request.failedRowsOnly == true,
                ),
            )
            dbBatchOperation.token
        }
    }

    private fun isExportInProgress(brandToken: Token<BRAND>, userToken: Token<USER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductExportChunkQueries.asyncExportInProgressExistsForBrandAndUser(
                session = session,
                brandToken = brandToken,
                userToken = userToken,
                isItemOfKind = { itemToken ->
                    BulkProductExportChunkKindResolver.resolveKind(itemToken) == BulkProductExportChunkKind.ANNOTATED_FILE
                },
                createdAfter = clock.currentDateTime().minusMinutes(settings.get(LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES)),
            )
        }
    }
}
