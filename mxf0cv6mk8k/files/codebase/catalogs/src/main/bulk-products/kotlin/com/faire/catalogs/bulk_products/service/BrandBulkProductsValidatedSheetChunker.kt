package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.BrandBulkProductsSheetImportJob
import com.faire.catalogs.bulk_products.BulkProductUploadPeteRecorder
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.images.PassPhotoAssignmentPlanner
import com.faire.catalogs.bulk_products.images.PassPhotoPlan
import com.faire.catalogs.bulk_products.images.PhotoSheetViewReader
import com.faire.catalogs.bulk_products.metrics.BulkImagePassPlanOutcomeMetric
import com.faire.catalogs.bulk_products.metrics.BulkImagePassPlanOutcomeMetric.Outcome
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.external.BatchOperationItemQueries
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.settings.Settings
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

private const val MAX_PRODUCT_TOKENS_PER_DELETED_LOOKUP = 500
private const val PUBLISH_GROUP_SIZE = 10
private const val MAX_ITEM_TOKENS_PER_LOOKUP = 500

internal data class BrandBulkProductsImportRunInfo(
    val isComplete: Boolean,
    val importRunId: Id<DbCatalogsBulkProductImportRun>,
    val documentId: String,
    val importType: ImportType,
    val passMode: Mode,
    val brandToken: Token<BRAND>,
    val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
) {
    fun toChunkContext(job: BrandBulkProductsSheetImportJob): BrandBulkProductsChunkContext {
        return BrandBulkProductsChunkContext(
            importRunId = importRunId,
            documentId = documentId,
            importType = importType,
            passMode = passMode,
            brandToken = brandToken,
            runToken = runToken,
            batchOperationToken = job.batchOperationToken,
            localeKey = job.localeKey,
            submittedByUserToken = job.submittedByUserToken,
            productCreationSource = job.productCreationSource,
        )
    }

    companion object {
        fun loadAndMarkInProgress(
            session: WriteSession,
            batchOperationToken: Token<BATCH_OPERATION>,
        ): BrandBulkProductsImportRunInfo? {
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.singleByBatchOperationTokenOrNull(
                session = session,
                batchToken = batchOperationToken,
            ) ?: return null

            val passMode = dbBulkProductImportRun.resolvedMode
            val isRevalidatablePending = dbBulkProductImportRun.status == PENDING &&
                BulkImportRunLifecycle.isRevalidatableBulkUploaderDryRun(
                    dbBulkProductImportRun.type,
                    passMode,
                )
            val isAlreadyFinished = dbBulkProductImportRun.status == COMPLETE || isRevalidatablePending
            if (!isAlreadyFinished) {
                dbBulkProductImportRun.status = IN_PROGRESS
                dbBulkProductImportRun.mode = passMode
                session.update(dbBulkProductImportRun)
            }

            return BrandBulkProductsImportRunInfo(
                isComplete = isAlreadyFinished,
                importRunId = dbBulkProductImportRun.id,
                documentId = dbBulkProductImportRun.documentId,
                importType = dbBulkProductImportRun.type,
                passMode = passMode,
                brandToken = dbBulkProductImportRun.brandToken,
                runToken = dbBulkProductImportRun.token,
            )
        }
    }
}

/** Carries the mode captured for this pass so pass-level outcomes do not depend on later changes to the run. */
internal data class BrandBulkProductsChunkContext(
    val importRunId: Id<DbCatalogsBulkProductImportRun>,
    val documentId: String,
    val importType: ImportType,
    val passMode: Mode,
    val brandToken: Token<BRAND>,
    val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    val batchOperationToken: Token<BATCH_OPERATION>,
    val localeKey: LocaleKey,
    val submittedByUserToken: Token<USER>?,
    val productCreationSource: ProductCreationSource?,
)

@Singleton
internal class BrandBulkProductsValidatedSheetChunker @Inject constructor(
    private val transactor: Transactor,
    private val bulkProductsSheetProductChunker: BulkProductsSheetProductChunker,
    private val chunkerKeyValidator: ChunkerKeyValidator,
    private val jobPublisher: JobPublisher,
    private val bulkProductImportStateTransitioner: BulkProductImportStateTransitioner,
    private val dbBatchOperationFactory: DbBatchOperation.Factory,
    private val productSheetStore: ProductSheetStore,
    private val settings: Settings,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore,
    private val passPhotoAssignmentPlanner: PassPhotoAssignmentPlanner,
    private val keyColumnProvider: KeyColumnProvider,
    private val bulkProductUploadPeteRecorder: BulkProductUploadPeteRecorder,
) {
    fun chunkAndPublish(
        context: BrandBulkProductsChunkContext,
        unvalidatedProductSheet: UnvalidatedSheet,
        identifierRow: UnvalidatedRow,
        importLogger: ImportLogger,
    ): JobRun {
        val importRunId = context.importRunId
        val documentId = context.documentId

        val chunksToProcess = try {
            val unvalidatedChunks = bulkProductsSheetProductChunker.getRowChunksFromSheet(
                context.importType,
                unvalidatedProductSheet,
                identifierRow,
            )
            val keyValidatedChunksResult = chunkerKeyValidator.deduplicate(unvalidatedChunks) { productTokens ->
                findSoftDeletedProductTokens(productTokens, context.brandToken)
            }
            logErrorsForChunks(keyValidatedChunksResult.chunksWithErrors, importLogger)
            keyValidatedChunksResult.validKeyChunks as List<UnvalidatedRowChunk>
        } catch (exception: Exception) {
            val message = "Could not chunk $documentId for DbCatalogsBulkProductImportRun[$importRunId]"
            return JobRun.retry(message, exception)
        }

        val headerRows = unvalidatedProductSheet.rows.takeWhile { it.rowNumber <= identifierRow.rowNumber }

        if (chunksToProcess.isEmpty()) {
            bulkProductImportStateTransitioner.markImportRunAsSuccess(importRunId, context.batchOperationToken)
            return JobRun.done()
        }

        val byteRanges = productSheetStore.saveChunksToS3(chunksToProcess, headerRows, documentId)

        transactor.callPrimary { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findByToken(session, context.runToken)
            dbBulkProductImportRun.productsToProcessCount = chunksToProcess.size.toLong()
            session.update(dbBulkProductImportRun)
        }

        processChunks(context, identifierRow, chunksToProcess, byteRanges)

        return JobRun.done()
    }

    private fun processChunks(
        context: BrandBulkProductsChunkContext,
        identifierRow: UnvalidatedRow,
        chunksToProcess: List<UnvalidatedRowChunk>,
        byteRanges: List<LongRange>,
    ) {
        val existingItemKeys = transactor.callPrimaryReadOnly { session ->
            chunksToProcess.map { it.getKeyForBatchOperationItem() }.chunked(MAX_ITEM_TOKENS_PER_LOOKUP)
                .flatMapTo(mutableSetOf()) { itemKeys ->
                    BatchOperationItemQueries.findByBatchOperationAndItemTokens(
                        session,
                        context.batchOperationToken,
                        itemKeys,
                    ).keys
                }
        }
        val missingIndices = chunksToProcess.indices.filter {
            chunksToProcess[it].getKeyForBatchOperationItem() !in existingItemKeys
        }

        if (missingIndices.isEmpty()) {
            return
        }

        val assignedImagesOfChunks = if (
            llmBulkUploadAndActionsExperiment.isEnabled(context.brandToken) && context.importType != VALIDATION_ONLY
        ) {
            planPassPhotos(context, identifierRow, chunksToProcess)
        } else {
            null
        }

        val chunksToPublish = missingIndices.map { chunksToProcess[it] }
        transactor.callPrimary { session ->
            createBatchOperationItemsForChunks(session, context.importRunId, chunksToPublish)
        }

        val jobsToPublish = createJobsToPublish(context, chunksToProcess, byteRanges, assignedImagesOfChunks)
            .slice(missingIndices)
        var publishedCount = 0
        try {
            for (jobGroup in jobsToPublish.chunked(PUBLISH_GROUP_SIZE)) {
                try {
                    jobPublisher.publishInBatch(jobGroup)
                    publishedCount += jobGroup.size
                } catch (batchFailure: Exception) {
                    for (job in jobGroup) {
                        jobPublisher.publish(job)
                        publishedCount++
                    }
                }
            }
        } catch (exception: Exception) {
            removeBatchOperationItemsForChunks(
                context,
                chunksToPublish.drop(publishedCount),
                exception,
            )
            throw exception
        }
    }

    private fun removeBatchOperationItemsForChunks(
        context: BrandBulkProductsChunkContext,
        chunks: List<UnvalidatedRowChunk>,
        publishFailure: Exception,
    ) {
        try {
            transactor.callPrimary { session ->
                BatchOperationItemQueries.findByBatchOperationAndItemTokens(
                    session,
                    context.batchOperationToken,
                    chunks.map { it.getKeyForBatchOperationItem() },
                ).values.forEach { session.delete(it) }
            }
        } catch (cleanupFailure: Exception) {
            publishFailure.addSuppressed(cleanupFailure)
            logger.error(
                cleanupFailure,
                "Could not remove the batch items of unpublished chunks, the retry will skip them",
                passPhotoLogMetadata(context),
            )
        }
    }

    /**
     * Decides once for the whole pass which uploaded photo goes to which product, from a fresh listing of the run's
     * uploads, and returns each chunk's photos in chunk order. Null leaves every job to today's in-job matching: no
     * photos were uploaded, the plan does not cover every job, or listing, reading the sheet, planning or saving the
     * audit failed, which must never fail the file split. Each call records one [BulkImagePassPlanOutcomeMetric].
     *
     * The audit is saved only when every job will carry the plan, and before the batch items are created so that no
     * S3 call sits between creating them and publishing the jobs. It records the split's decision, not what the jobs
     * attached: a job still drops entries for a product that is not new or already names its images, a photo gone by
     * the time it moves, or the experiment turned off by then. A second delivery of the same split running at the
     * same time can overwrite it.
     * PETE recording stays outside the planning fallback so a delivery failure cannot discard the already-audited plan.
     */
    private fun planPassPhotos(
        context: BrandBulkProductsChunkContext,
        identifierRow: UnvalidatedRow,
        chunksToProcess: List<UnvalidatedRowChunk>,
    ): List<List<AssignedImage>>? {
        val planning = try {
            resolvePassPhotos(context, identifierRow, chunksToProcess)
        } catch (e: RuntimeException) {
            logger.warn(e, "Failed to plan the photos of a bulk upload pass", passPhotoLogMetadata(context))
            PassPhotoPlanning(Outcome.PLANNING_THREW)
        }
        BulkImagePassPlanOutcomeMetric.increment(
            BulkImagePassPlanOutcomeMetric.Labels.OUTCOME withValue planning.outcome,
        )
        val plan = planning.resolvedPlan
        if (plan != null) {
            bulkProductUploadPeteRecorder.recordPlannedPass(
                brandToken = context.brandToken,
                runToken = context.runToken,
                batchOperationToken = context.batchOperationToken,
                passMode = context.passMode,
                photoCount = planning.photoCount,
                plan = plan,
            )
        }
        return planning.assignedImagesOfChunks
    }

    private fun resolvePassPhotos(
        context: BrandBulkProductsChunkContext,
        identifierRow: UnvalidatedRow,
        chunksToProcess: List<UnvalidatedRowChunk>,
    ): PassPhotoPlanning {
        val listing = brandBulkProductImageFileStore.getImageKeys(context.brandToken, context.runToken)
        if (listing.isEmpty()) return PassPhotoPlanning(Outcome.NO_PHOTOS)

        val sheetView = PhotoSheetViewReader.read(
            identifierRow = identifierRow,
            productNameColumns = setOf(keyColumnProvider.get(), keyColumnProvider.getFallback()),
            productChunks = chunksToProcess.map { it.rows },
        )
        val plan = when (val plan = passPhotoAssignmentPlanner.plan(context.brandToken, sheetView, listing)) {
            is PassPhotoPlan.Resolved -> plan
            PassPhotoPlan.Failed -> {
                logger.warn("The photo planner failed for a bulk upload pass", passPhotoLogMetadata(context))
                return PassPhotoPlanning(Outcome.PLANNER_FAILED)
            }
        }
        val assignedImagesOfChunks = assignedImagesOfChunks(context, plan, chunksToProcess)
            ?: return PassPhotoPlanning(Outcome.PLAN_MISSED_JOBS)

        productSheetStore.saveAssignmentAudit(plan.audit, context.documentId, context.batchOperationToken)
        return PassPhotoPlanning(
            outcome = Outcome.PLANNED,
            assignedImagesOfChunks = assignedImagesOfChunks,
            resolvedPlan = plan,
            photoCount = listing.size,
        )
    }

    private fun createBatchOperationItemsForChunks(
        session: WriteSession,
        bulkProductImportRunId: Id<DbCatalogsBulkProductImportRun>,
        unvalidatedChunks: List<UnvalidatedRowChunk>,
    ) {
        val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findById(session, bulkProductImportRunId)
        val dbBatchOperation = BatchOperationQueries.findByToken(session, dbBulkProductImportRun.batchOperationToken!!)

        for (unvalidatedChunk in unvalidatedChunks) {
            val batchOperationItemKey = unvalidatedChunk.getKeyForBatchOperationItem()
            dbBatchOperationFactory.addItem(session, dbBatchOperation, batchOperationItemKey)
        }
        session.update(dbBatchOperation)
    }

    private fun createJobsToPublish(
        context: BrandBulkProductsChunkContext,
        chunksToProcess: List<UnvalidatedRowChunk>,
        byteRanges: List<LongRange>,
        assignedImagesOfChunks: List<List<AssignedImage>>?,
    ): List<ChunkImportJob> {
        val chunksMetadata = chunksToProcess.map { it.toMetadata() }
        val useExpressQueue = chunksMetadata.size <= settings.get(BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD)
        val assignedImagesOfJobs = assignedImagesOfChunks ?: chunksToProcess.map { null }

        return chunksMetadata.zip(byteRanges).zip(assignedImagesOfJobs) { (chunkMetadata, byteRange), assignedImages ->
            createProductGroupImportJob(
                context = context,
                byteRange = byteRange,
                chunkMetadata = chunkMetadata,
                useExpressQueue = useExpressQueue,
                assignedImages = assignedImages,
            )
        }
    }

    /**
     * Every job of the pass carries the plan's list, or the whole pass gets null. A first row the plan does not know,
     * or a lookup that throws, means the plan and the chunks disagree, and a single job left to today's matching could
     * take a photo the plan gave to another product.
     */
    private fun assignedImagesOfChunks(
        context: BrandBulkProductsChunkContext,
        photoPlan: PassPhotoPlan.Resolved,
        chunksToProcess: List<UnvalidatedRowChunk>,
    ): List<List<AssignedImage>>? {
        val lookupFailures = mutableListOf<RuntimeException>()
        val assignedImages = chunksToProcess.map { chunk ->
            try {
                photoPlan.assignedImagesOf(chunk.rows.first().rowNumber)
            } catch (e: RuntimeException) {
                lookupFailures += e
                null
            }
        }
        val missedRowCount = assignedImages.count { it == null }
        if (missedRowCount == 0) return assignedImages.filterNotNull()

        logger.warn(
            "Failed to read the planned photos of every product of a bulk upload pass, leaving the pass to in-job matching",
            passPhotoLogMetadata(context) + ("missed-row-count" to missedRowCount),
            lookupFailures.firstOrNull(),
        )
        return null
    }

    private fun passPhotoLogMetadata(context: BrandBulkProductsChunkContext): Map<String, Any> {
        return mapOf(
            LogMetadataKeys.BRAND_TOKEN to context.brandToken.id,
            "bulk-product-import-run-token" to context.runToken.id,
        )
    }

    private fun createProductGroupImportJob(
        context: BrandBulkProductsChunkContext,
        byteRange: LongRange,
        chunkMetadata: ChunkMetadata,
        useExpressQueue: Boolean,
        assignedImages: List<AssignedImage>?,
    ): ChunkImportJob = if (useExpressQueue) {
        ExpressQueueProductGroupImportJob(
            brandToken = context.brandToken,
            runToken = context.runToken,
            importRunId = context.importRunId,
            importType = context.importType,
            documentId = context.documentId,
            localeKey = context.localeKey,
            submittedByUserToken = context.submittedByUserToken,
            batchOperationToken = context.batchOperationToken,
            productCsvByteRange = byteRange,
            chunkMetadata = chunkMetadata,
            productCreationSource = context.productCreationSource,
            assignedImages = assignedImages,
        )
    } else {
        ProductGroupImportJob(
            brandToken = context.brandToken,
            runToken = context.runToken,
            importRunId = context.importRunId,
            importType = context.importType,
            documentId = context.documentId,
            localeKey = context.localeKey,
            submittedByUserToken = context.submittedByUserToken,
            batchOperationToken = context.batchOperationToken,
            productCsvByteRange = byteRange,
            chunkMetadata = chunkMetadata,
            productCreationSource = context.productCreationSource,
            assignedImages = assignedImages,
        )
    }

    private fun findSoftDeletedProductTokens(
        productTokens: Set<Token<PRODUCT>>,
        brandToken: Token<BRAND>,
    ): Set<Token<PRODUCT>> {
        return transactor.callPrimaryReadOnly { session ->
            productTokens.chunked(MAX_PRODUCT_TOKENS_PER_DELETED_LOOKUP).flatMapTo(mutableSetOf()) { productTokenBatch ->
                ProductQueries.findSoftDeletedTokensForBrand(session, productTokenBatch, brandToken)
            }
        }
    }

    private fun logErrorsForChunks(
        chunksWithErrors: List<Pair<RowChunk<*, *>, BulkImportError>>,
        importLogger: ImportLogger,
    ) {
        for (chunkWithError in chunksWithErrors) {
            importLogger.logRowChunkError(chunkWithError.first, chunkWithError.second)
        }
    }
}

private class PassPhotoPlanning(
    val outcome: Outcome,
    val assignedImagesOfChunks: List<List<AssignedImage>>? = null,
    val resolvedPlan: PassPhotoPlan.Resolved? = null,
    val photoCount: Int = 0,
)
