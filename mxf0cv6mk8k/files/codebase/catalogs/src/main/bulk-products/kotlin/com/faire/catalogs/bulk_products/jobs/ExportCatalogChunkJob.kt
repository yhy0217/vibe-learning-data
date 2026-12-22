package com.faire.catalogs.bulk_products.jobs

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.SortBy.NAME_ASC
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.core.jobqueue.EntitySpecificMqJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.external.BatchOperationItemQueries
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.faire.xlsx.writers.StreamingXlsxWriterAndFormatter
import com.google.inject.Key
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.Buffer

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_EXPORT)

internal data class ExportCatalogChunkJob(
    val bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>,
    val partition: Partition,
    val localeKey: LocaleKey,
    val exportFilters: ExportProductFilters,
    val exportColumnFilters: ExportColumnFilters? = null,
) : EntitySpecificMqJob {
    override fun currentUserEntity(): CurrentUserEntity {
        return CurrentUserEntity.Brand(exportFilters.brandToken)
    }

    override fun additionalSeedMapEntries(): Map<Key<*>, Any> {
        return localeKey.seedMap()
    }
}

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class ExportCatalogChunkJobHandler @Inject constructor(
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore,
    private val bulkProductsExportGenerator: BulkProductsExportGenerator,
    private val exportCatalogChunkJobStateTransitioner: ExportCatalogChunkJobStateTransitioner,
    private val transactor: Transactor,
) : JobHandler<ExportCatalogChunkJob> {
    override fun handle(job: ExportCatalogChunkJob): JobRun {
        val (documentId, isComplete, brandToken) = transactor.callReplicaReadOnly { session ->
            val dbBulkProductExportChunk = CatalogsBulkProductExportChunkQueries.findById(session, job.bulkProductExportChunkId)
            val dbBatchOperationItem = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session = session,
                batchOperationToken = dbBulkProductExportChunk.batchOperationToken,
                itemToken = dbBulkProductExportChunk.batchOperationItemToken,
            )
            val isComplete = dbBatchOperationItem.completedAt != null

            Triple(dbBulkProductExportChunk.documentId, isComplete, dbBulkProductExportChunk.brandToken)
        }

        // Return early if job has been preempted
        if (isComplete) {
            logger.info("Skipping DbCatalogsBulkProductExportChunk[${job.bulkProductExportChunkId}]")
            return JobRun.skip("DbCatalogsBulkProductExportChunk[${job.bulkProductExportChunkId}] already completed")
        }

        val sheets = bulkProductsExportGenerator.generate(
            job.exportFilters,
            NAME_ASC,
            brandToken,
            job.exportColumnFilters ?: ExportColumnFilters(taxonomyTypes = null),
            job.partition,
        )

        val buffer = Buffer()
        StreamingXlsxWriterAndFormatter.writeSheetsToOutputStream(sheets, buffer.outputStream())
        brandExportedCatalogFileStore.saveToS3(documentId, buffer.inputStream())

        exportCatalogChunkJobStateTransitioner.completeChunk(job.bulkProductExportChunkId)
        return JobRun.done()
    }

    override fun onDeadLettered(
        job: ExportCatalogChunkJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        // Fail chunk, ignore if an error occurs, such as OptimisticLockException, while trying
        // to preempt other jobs
        try {
            exportCatalogChunkJobStateTransitioner.failChunkAndAbortExport(job.bulkProductExportChunkId)
        } catch (throwable: Throwable) {
            logger.error(throwable, "Failed to pre-emptively fail export chunks")
        }

        return defaultMetricTags
    }
}
