package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportRun
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.jobs.ExportCatalogChunkJob
import com.faire.catalogs.bulk_products.jobs.ExportCatalogChunkJobStateTransitioner
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.external.DbBatchOperationItemTable
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.Settings
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class BrandCatalogPartitionJob(
    val exportFilters: ExportProductFilters,
    val brandToken: Token<BRAND>,
    val batchOperationToken: Token<BATCH_OPERATION>,
    val exportColumnFilters: ExportColumnFilters? = null,
) : MqJob

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandCatalogPartitionJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val brandCatalogPartitioner: BrandCatalogPartitioner,
    private val batchOperationFactory: DbBatchOperation.Factory,
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore,
    private val dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory,
    private val dbBulkProductExportRunFactory: DbCatalogsBulkProductExportRun.Factory,
    private val jobPublisher: JobPublisher,
    private val exportCatalogChunkJobStateTransitioner: ExportCatalogChunkJobStateTransitioner,
    private val settings: Settings,
) : JobHandler<BrandCatalogPartitionJob> {
    override fun handle(job: BrandCatalogPartitionJob): JobRun {
        val wasJobProcessed = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBatchOperationItemTable) { items ->
                val batchOperations = join(items.batchOperation)
                addEq(batchOperations.token, job.batchOperationToken)
            }.exists()
        }

        if (wasJobProcessed) return JobRun.done()

        val maxOptionsPerPartition = settings.get(BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE)
        val partitions = brandCatalogPartitioner.getPartitions(job.exportFilters, maxOptionsPerPartition)
        val recordExportRun = partitions.isNotEmpty() && settings.get(job.brandToken, ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204)

        val (batchOperationToken, exportJobs) = transactor.callPrimary { session ->
            val dbBatchOperation = BatchOperationQueries.findByToken(session, job.batchOperationToken)
            if (recordExportRun) {
                dbBulkProductExportRunFactory.create(
                    session = session,
                    batchOperationToken = dbBatchOperation.token,
                    includeUnpublished = job.exportFilters.includeUnpublished == true,
                    selectedProductCount = job.exportFilters.productTokens?.size,
                    productFilters = job.exportFilters.productFilters,
                )
            }

            dbBatchOperation.token to partitions.mapIndexed { index, partition ->
                val documentId = brandExportedCatalogFileStore.getDocumentId(dbBatchOperation.token, chunkNumber = index)
                val itemToken = "${dbBatchOperation.token}::$index"
                batchOperationFactory.addItem(session, dbBatchOperation, itemToken)
                val dbBulkProductExportChunk = dbBulkProductExportChunkFactory.create(
                    session = session,
                    batchOperationToken = dbBatchOperation.token,
                    batchOperationItemToken = itemToken,
                    brandToken = job.brandToken,
                    userToken = dbBatchOperation.userToken,
                    startingKey = partition.start.productName,
                    endingKey = partition.end.productName,
                    chunkNumber = index,
                    documentId = documentId,
                )

                ExportCatalogChunkJob(
                    bulkProductExportChunkId = dbBulkProductExportChunk.id,
                    partition = partition,
                    localeKey = BrandQueries.getBrandOwnerLocaleKey(session, job.brandToken)
                        ?: UserQueries.findByToken(session, dbBatchOperation.userToken).localeKey
                        ?: LocaleKey.ENGLISH,
                    exportFilters = job.exportFilters,
                    exportColumnFilters = job.exportColumnFilters,
                )
            }
        }

        try {
            jobPublisher.publishInBatch(exportJobs)
        } catch (throwable: Throwable) {
            logger.error(throwable, "Failed to publish export jobs")
            exportCatalogChunkJobStateTransitioner.abortExport(batchOperationToken)
        }

        return JobRun.done()
    }
}
