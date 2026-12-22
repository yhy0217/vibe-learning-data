package com.faire.catalogs.bulk_products.jobs

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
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
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.external.DbBatchOperationItemTable
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CollectionBulkAddProductsPartitionJob(
    val brandToken: Token<BRAND>,
    val batchOperationToken: Token<BATCH_OPERATION>,
) : MqJob

private const val EMPTY_EXPORT_CHUNK_NUMBER = 0
private const val NO_PRODUCT_KEY = ""

private val logger = Logger.getLogger(ProductArea.CORE_COLLECTIONS)

/**
 * Splits the brand's published, for-sale products into catalog partitions and adds one batch item, export chunk and
 * [CollectionBulkAddProductsExportJob] per partition. With no partitions, it adds one empty chunk and fails it, so
 * the requester gets the failed-export email.
 */
@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class CollectionBulkAddProductsPartitionJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val brandCatalogPartitioner: BrandCatalogPartitioner,
    private val batchOperationFactory: DbBatchOperation.Factory,
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore,
    private val dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory,
    private val jobPublisher: JobPublisher,
    private val exportCatalogChunkJobStateTransitioner: ExportCatalogChunkJobStateTransitioner,
    private val settings: Settings,
) : JobHandler<CollectionBulkAddProductsPartitionJob> {
    override fun handle(job: CollectionBulkAddProductsPartitionJob): JobRun {
        val wasJobProcessed = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBatchOperationItemTable) { items ->
                val batchOperations = join(items.batchOperation)
                addEq(batchOperations.token, job.batchOperationToken)
            }.exists()
        }

        if (wasJobProcessed) return JobRun.done()

        val exportFilters = ExportProductFilters(
            brandToken = job.brandToken,
            currentTimeInMillis = clock.currentTimeMillis(),
            productFilters = BrandProductsFilterRequest(state = StateCategory.ACTIVE),
        )
        val maxOptionsPerPartition = settings.get(BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE)
        val partitions = brandCatalogPartitioner.getPartitions(exportFilters, maxOptionsPerPartition)
        if (partitions.isEmpty()) {
            val emptyChunkId = transactor.callPrimary { session ->
                val dbBatchOperation = BatchOperationQueries.findByToken(session, job.batchOperationToken)
                val itemToken = BulkProductExportChunkKindResolver.collectionBulkAddProductsItemToken(
                    requestedAt = dbBatchOperation.createdAt,
                    chunkNumber = EMPTY_EXPORT_CHUNK_NUMBER,
                )
                batchOperationFactory.addItem(session, dbBatchOperation, itemToken)
                dbBulkProductExportChunkFactory.create(
                    session = session,
                    batchOperationToken = dbBatchOperation.token,
                    batchOperationItemToken = itemToken,
                    brandToken = job.brandToken,
                    userToken = dbBatchOperation.userToken,
                    startingKey = NO_PRODUCT_KEY,
                    endingKey = NO_PRODUCT_KEY,
                    chunkNumber = EMPTY_EXPORT_CHUNK_NUMBER,
                    documentId = brandExportedCatalogFileStore.getDocumentId(dbBatchOperation.token, EMPTY_EXPORT_CHUNK_NUMBER),
                ).id
            }
            exportCatalogChunkJobStateTransitioner.failChunk(emptyChunkId)
            return JobRun.done()
        }

        val exportJobs = transactor.callPrimary { session ->
            val dbBatchOperation = BatchOperationQueries.findByToken(session, job.batchOperationToken)
            val localeKey = BrandQueries.getBrandOwnerLocaleKey(session, job.brandToken)
                ?: UserQueries.findByToken(session, dbBatchOperation.userToken).localeKey
                ?: LocaleKey.ENGLISH

            partitions.mapIndexed { index, partition ->
                val itemToken = BulkProductExportChunkKindResolver.collectionBulkAddProductsItemToken(
                    requestedAt = dbBatchOperation.createdAt,
                    chunkNumber = index,
                )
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
                    documentId = brandExportedCatalogFileStore.getDocumentId(dbBatchOperation.token, chunkNumber = index),
                )

                CollectionBulkAddProductsExportJob(
                    bulkProductExportChunkId = dbBulkProductExportChunk.id,
                    partition = partition,
                    localeKey = localeKey,
                    exportFilters = exportFilters,
                )
            }
        }

        try {
            jobPublisher.publishInBatch(exportJobs)
        } catch (throwable: Throwable) {
            logger.error(
                throwable,
                "Failed to publish bulk add products export jobs",
                mapOf(LogMetadataKeys.BRAND_TOKEN to job.brandToken.id) + CustomLogDetails.metadata(
                    "batchOperationToken" to job.batchOperationToken.id,
                ),
            )
            exportCatalogChunkJobStateTransitioner.abortExport(job.batchOperationToken)
        }

        return JobRun.done()
    }
}
