package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.BulkProductsRowChunkConverter
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunkProcessor
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunker
import com.faire.catalogs.bulk_products.service.ChunkImportJob
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.DeadLetteredChunkErrorResolver
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor
import com.faire.catalogs.bulk_products.service.ProductSheetParser
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.external.BatchOperationItemQueries
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.settings.Settings
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD))

/** Processes chunks for the active pass and rechecks the run before requesting completion. */
@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductGroupImportJobHandler @Inject constructor(
    private val productsEditorSheetProductChunkProcessor: BulkProductsSheetProductChunkProcessor,
    private val bulkProductImportStateTransitioner: BulkProductImportStateTransitioner,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val sheetLoggerFactory: SheetLogger.Factory,
    private val productSheetStore: ProductSheetStore,
    private val productSheetExtractor: ProductSheetExtractor,
    private val productSheetParser: ProductSheetParser,
    private val productsEditorRowChunkConverter: BulkProductsRowChunkConverter,
    private val bulkProductsSheetProductChunker: BulkProductsSheetProductChunker,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : JobHandler<ChunkImportJob> {
    override fun handle(job: ChunkImportJob): JobRun {
        val pass = when (val currentPass = checkCurrentPass(job)) {
            is PassCheck.Active -> currentPass
            is PassCheck.Inactive -> return JobRun.skip(currentPass.reason)
        }

        val coreImprovementsEnabled = settings.get(job.brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
        val sheetLogger = sheetLoggerFactory.create(job.runToken, bufferRowNotes = coreImprovementsEnabled)

        val isChunkProcessed = isChunkProcessed(job)
        if (isChunkProcessed) {
            markJobComplete(job)
            return JobRun.skip("Chunk already processed")
        }

        val processProductSheetResult = try {
            val unvalidatedProductSheet = checkNotNull(
                productSheetStore.getProductSheet(job.documentId, job.productCsvByteRange),
            ) {
                "Could not get chunk with byte range ${job.productCsvByteRange} for DbCatalogsBulkProductImportRun[${job.importRunId}]"
            }
            processUnvalidatedProductsSheet(
                unvalidatedProductSheet,
                job.brandToken,
                job.importType,
                sheetLogger,
                job.chunkMetadata,
                dropInvalidOptionalCells = coreImprovementsEnabled,
            )
        } catch (exception: Exception) {
            val message = "Could not process chunk with byte range ${job.productCsvByteRange} for " +
                "DbCatalogsBulkProductImportRun[${job.importRunId}]"
            return JobRun.retry(message, exception)
        }

        if (processProductSheetResult is ProcessProductSheetResult.Failure) {
            // errors will already be logged in the helpers
            markJobComplete(job)
            return JobRun.done()
        }

        check(processProductSheetResult is ProcessProductSheetResult.Success)

        try {
            productsEditorSheetProductChunkProcessor.processProductRowChunks(
                productOrOptionDataRows = processProductSheetResult.productOrOptionDataRows.map {
                    it.copy(linesheetType = pass.linesheetType)
                },
                brandToken = job.brandToken,
                importRunToken = job.runToken,
                batchOperationToken = job.batchOperationToken,
                importRunType = job.importType,
                submittedByUserToken = job.submittedByUserToken,
                productCreationSource = job.productCreationSource,
                importLogger = sheetLogger,
                importMode = pass.mode,
                assignedImages = job.assignedImages,
            )
        } catch (exception: Exception) {
            // Retry if there's an uncaught exception during processing
            val message = "Could not process ${job.documentId} for DbCatalogsBulkProductImportRun[${job.importRunId}]"
            return JobRun.retry(message, exception)
        }
        markJobComplete(job)
        return JobRun.done()
    }

    override fun onDeadLettered(
        job: ChunkImportJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        if (checkCurrentPass(job) is PassCheck.Inactive) {
            return defaultMetricTags
        }

        val isChunkProcessed = isChunkProcessed(job)

        if (!isChunkProcessed) {
            logChunkError(job, DeadLetteredChunkErrorResolver.resolveErrorLocalizationKey(jobRun.cause))
        }

        markJobComplete(job, isDeadLettered = true)

        return defaultMetricTags
    }

    private fun logChunkError(job: ChunkImportJob, errorLocalizationKey: String) {
        val bulkError = DeadLetteredChunkErrorResolver.buildChunkError(
            stringTranslator,
            job.localeKey,
            errorLocalizationKey,
        )

        val sheetLogger = sheetLoggerFactory.create(job.runToken, bufferRowNotes = false)
        sheetLogger.logChunkErrors(job.chunkMetadata, bulkError)
    }

    /**
     * The transition checks for COMPLETE atomically. This earlier read avoids an unnecessary
     * completion attempt and skips other inactive passes, such as a dry run back in PENDING.
     */
    private fun currentPassModeOrNull(job: ChunkImportJob): BulkProductImportRun.Mode? {
        return (readCurrentPass(job) as? PassCheck.Active)?.mode
    }

    private fun checkCurrentPass(job: ChunkImportJob): PassCheck {
        val pass = readCurrentPass(job)
        if (pass is PassCheck.Inactive) {
            slowLogger.info(
                key = "bulk-import-inactive-pass-chunk",
                messageSupplier = { pass.reason },
                metadataSupplier = { CustomLogDetails.metadata("runToken" to job.runToken.id, "status" to pass.status.name) },
            )
        }
        return pass
    }

    private fun readCurrentPass(job: ChunkImportJob): PassCheck {
        return transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, job.runToken)
            when {
                dbRun.batchOperationToken != job.batchOperationToken -> PassCheck.Inactive(
                    reason = "Chunk belongs to a previous bulk import pass",
                    status = dbRun.status,
                )
                dbRun.status != IN_PROGRESS -> PassCheck.Inactive(
                    reason = "Chunk's bulk import run is no longer in progress (status=${dbRun.status})",
                    status = dbRun.status,
                )
                else -> PassCheck.Active(dbRun.resolvedMode, dbRun.linesheetType)
            }
        }
    }

    private fun isChunkProcessed(job: ChunkImportJob): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.isChunkProcessed(session, job.importRunId, job.chunkMetadata.rowNumbers)
        }
    }

    /**
     * Attempts to parse the UnvalidatedSheet into ProductOrOptionDataRows. Returns null if conversion could not be made
     */
    private fun processUnvalidatedProductsSheet(
        unvalidatedProductSheet: UnvalidatedSheet,
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        importLogger: ImportLogger,
        chunkMetadata: ChunkMetadata,
        dropInvalidOptionalCells: Boolean,
    ): ProcessProductSheetResult {
        val extractionResult = productSheetExtractor.extractIdentifierRow(unvalidatedProductSheet, importType)
        // We can assume this is a Success since we created the CSV from an UnvalidatedSheet which already passed
        // the FileLevelValidator checks in BrandBulkProductsImportJob
        val identifierRow = (extractionResult as ProductSheetExtractor.ExtractionResult.Success).value

        val parsedSheet = productSheetParser.validateAndParse(
            importType,
            unvalidatedProductSheet,
            identifierRow,
            importLogger,
            dropInvalidOptionalCells = dropInvalidOptionalCells,
        )

        if (importType != VALIDATION_ONLY && parsedSheet.errorRowNumbers.isNotEmpty()) {
            val errorRowNumbers = parsedSheet.errorRowNumbers.toSet()
            importLogger.logChunkErrors(
                chunkMetadata.copy(rowNumbers = chunkMetadata.rowNumbers.filterNot { it in errorRowNumbers }),
                stringTranslator.getError("xlsx_bulk_uploader.error.error_in_chunk", parsedSheet.errorRowNumbers.first()),
            )
            return ProcessProductSheetResult.Failure
        }

        val validatedChunks = bulkProductsSheetProductChunker.getRowChunksFromSheet(
            parsedSheet.sheet,
            identifierRow,
        )
        val productOrOptionDataRowChunk = productsEditorRowChunkConverter.toProductOrOptionDataRowChunks(
            validatedRowChunks = validatedChunks,
            brandToken = brandToken,
            logger = importLogger,
        )

        // there should only be one chunk at most
        val productOrOptionDataRows = productOrOptionDataRowChunk.singleOrNull()?.productOrOptionDataRows

        return if (productOrOptionDataRows.isNullOrEmpty()) {
            ProcessProductSheetResult.Failure
        } else {
            ProcessProductSheetResult.Success(productOrOptionDataRows)
        }
    }

    private fun markJobComplete(
        job: ChunkImportJob,
        isDeadLettered: Boolean = false,
    ) {
        bulkProductImportStateTransitioner.jobCompleted(
            job.batchOperationToken,
            job.chunkMetadata,
            isDeadLettered,
        )

        if (!isImportComplete(job.importRunId, job.batchOperationToken)) return
        if (currentPassModeOrNull(job) == null) return

        val newStatus = bulkProductImportStateTransitioner.markImportRunAsSuccess(
            bulkProductImportRunId = job.importRunId,
            batchOperationToken = job.batchOperationToken,
        )
        if (newStatus == BulkProductImportRun.ImportStatus.COMPLETE) {
            jobPublisher.publish(OrderProductsJob(job.importRunId))
        }
    }

    private fun isImportComplete(
        importRunId: Id<DbCatalogsBulkProductImportRun>,
        batchOperationToken: Token<BATCH_OPERATION>,
    ): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            if (dbBulkProductImportRun.batchOperationToken != batchOperationToken) {
                return@callPrimaryReadOnly false
            }
            val numberOfProductsToProcess = dbBulkProductImportRun.productsToProcessCount
            // handling for old imports which did not set productsToProcessCount field
            if (numberOfProductsToProcess == null) {
                return@callPrimaryReadOnly !BatchOperationItemQueries.areBatchOperationItemsIncomplete(
                    session = session,
                    batchOperationToken = batchOperationToken,
                )
            }

            val numberOfProductsProcessed = BatchOperationItemQueries.countCompletedItemsByOperationToken(
                session,
                batchOperationToken,
            )

            numberOfProductsToProcess == numberOfProductsProcessed
        }
    }

    private sealed interface PassCheck {
        data class Active(
            val mode: BulkProductImportRun.Mode,
            val linesheetType: BulkProductImportRun.LinesheetConfigType,
        ) : PassCheck

        data class Inactive(val reason: String, val status: ImportStatus) : PassCheck
    }

    private sealed interface ProcessProductSheetResult {
        data class Success(
            val productOrOptionDataRows: List<ProductOrOptionDataRow>,
        ) : ProcessProductSheetResult

        data object Failure : ProcessProductSheetResult
    }
}
