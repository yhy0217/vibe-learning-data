package com.faire.catalogs.bulk_products.jobs

import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsWriter
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.core.jobqueue.EntitySpecificMqJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.external.BatchOperationItemQueries
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.google.inject.Key
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CORE_COLLECTIONS)

internal data class CollectionBulkAddProductsExportJob(
    val bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>,
    val partition: Partition,
    val localeKey: LocaleKey,
    val exportFilters: ExportProductFilters,
) : EntitySpecificMqJob {
    override fun currentUserEntity(): CurrentUserEntity {
        return CurrentUserEntity.Brand(exportFilters.brandToken)
    }

    override fun additionalSeedMapEntries(): Map<Key<*>, Any> {
        return localeKey.seedMap()
    }
}

@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class CollectionBulkAddProductsExportJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val collectionBulkAddProductsWriter: CollectionBulkAddProductsWriter,
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore,
    private val exportCatalogChunkJobStateTransitioner: ExportCatalogChunkJobStateTransitioner,
) : JobHandler<CollectionBulkAddProductsExportJob> {
    override fun handle(job: CollectionBulkAddProductsExportJob): JobRun {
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

        val file = collectionBulkAddProductsWriter.writePartition(job.exportFilters, job.partition)
        brandExportedCatalogFileStore.saveToS3(documentId, file.inputStream())
        exportCatalogChunkJobStateTransitioner.completeChunk(job.bulkProductExportChunkId)
        return JobRun.done()
    }

    override fun onDeadLettered(
        job: CollectionBulkAddProductsExportJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        try {
            exportCatalogChunkJobStateTransitioner.failChunkAndAbortExport(job.bulkProductExportChunkId)
        } catch (exception: Exception) {
            logger.error(
                exception,
                "Failed to fail bulk add products export chunk ${job.bulkProductExportChunkId}",
                mapOf(LogMetadataKeys.BRAND_TOKEN to job.exportFilters.brandToken.id),
            )
        }
        return defaultMetricTags
    }
}
