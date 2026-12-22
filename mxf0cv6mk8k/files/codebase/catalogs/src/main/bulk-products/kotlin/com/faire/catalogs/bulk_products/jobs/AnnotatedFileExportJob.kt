package com.faire.catalogs.bulk_products.jobs

import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookExporter
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.jobqueue.EntitySpecificMqJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.external.BatchOperationItemQueries
import com.faire.localization.CurrentUserEntity
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_EXPORT)

internal data class AnnotatedFileExportJob(
    val bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>,
    val brandToken: Token<BRAND>,
    val bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    val rowNumbers: List<Int>,
    val issueCodes: List<BulkProductImportIssue.Code>,
    val failedRowsOnly: Boolean = false,
) : EntitySpecificMqJob {
    override fun currentUserEntity(): CurrentUserEntity {
        return CurrentUserEntity.Brand(brandToken)
    }
}

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class AnnotatedFileExportJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val annotatedWorkbookExporter: AnnotatedWorkbookExporter,
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore,
    private val exportCatalogChunkJobStateTransitioner: ExportCatalogChunkJobStateTransitioner,
) : JobHandler<AnnotatedFileExportJob> {
    override fun handle(job: AnnotatedFileExportJob): JobRun {
        val (documentId, isComplete) = transactor.callReplicaReadOnly { session ->
            val dbBulkProductExportChunk = CatalogsBulkProductExportChunkQueries.findById(session, job.bulkProductExportChunkId)
            val dbBatchOperationItem = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session = session,
                batchOperationToken = dbBulkProductExportChunk.batchOperationToken,
                itemToken = dbBulkProductExportChunk.batchOperationItemToken,
            )
            dbBulkProductExportChunk.documentId to (dbBatchOperationItem.completedAt != null)
        }
        if (isComplete) {
            return JobRun.skip("DbCatalogsBulkProductExportChunk[${job.bulkProductExportChunkId}] already completed")
        }

        val annotatedFile = annotatedWorkbookExporter.exportWithoutSizeGuard(
            brandToken = job.brandToken,
            runToken = job.bulkProductImportRunToken,
            request = BulkProductImportRunAnnotatedFileRequest(
                rowNumbers = job.rowNumbers,
                issueCodes = job.issueCodes,
                failedRowsOnly = job.failedRowsOnly,
            ),
        )
        brandExportedCatalogFileStore.saveToS3(documentId, annotatedFile.inputStream())
        exportCatalogChunkJobStateTransitioner.completeChunk(job.bulkProductExportChunkId)
        return JobRun.done()
    }

    override fun onDeadLettered(
        job: AnnotatedFileExportJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        try {
            exportCatalogChunkJobStateTransitioner.failChunk(job.bulkProductExportChunkId)
        } catch (exception: Exception) {
            logger.error(exception, "Failed to fail annotated file export chunk ${job.bulkProductExportChunkId}")
        }
        return defaultMetricTags
    }
}
