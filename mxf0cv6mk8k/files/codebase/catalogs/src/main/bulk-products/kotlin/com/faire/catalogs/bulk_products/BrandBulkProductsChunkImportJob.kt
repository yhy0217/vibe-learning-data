package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductsImportRunInfo
import com.faire.catalogs.bulk_products.service.BrandBulkProductsValidatedSheetChunker
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_UPLOAD
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val ERROR_READING_FILE_KEY = "xlsx_bulk_uploader.error.error_reading_file"

private val logger = Logger.getLogger(BULK_PRODUCT_UPLOAD)

internal data class BrandBulkProductsChunkImportJob(
    override val batchOperationToken: Token<BATCH_OPERATION>,
    override val localeKey: LocaleKey,
    override val submittedByUserToken: Token<USER>? = null,
    override val brandToken: Token<BRAND>,
    override val productCreationSource: ProductCreationSource?,
) : BrandBulkProductsSheetImportJob

@Singleton
@TagProductArea(BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsChunkImportJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val productSheetExtractor: ProductSheetExtractor,
    private val importRunLogFactory: DbBulkProductImportRunLogFactory,
    private val bulkProductImportStateTransitioner: BulkProductImportStateTransitioner,
    private val stringTranslator: StringTranslator,
    private val sheetLoggerFactory: SheetLogger.Factory,
    private val productSheetStore: ProductSheetStore,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val validatedSheetChunker: BrandBulkProductsValidatedSheetChunker,
) : JobHandler<BrandBulkProductsChunkImportJob> {

    override fun handle(job: BrandBulkProductsChunkImportJob): JobRun {
        val importRunInfo = transactor.callPrimary { session ->
            BrandBulkProductsImportRunInfo.loadAndMarkInProgress(session, job.batchOperationToken)
        } ?: return JobRun.abort("Could not find DbCatalogsBulkProductImportRun for DbBatchOperation[${job.batchOperationToken}]")

        val importRunId = importRunInfo.importRunId
        val runToken = importRunInfo.runToken
        val documentId = importRunInfo.documentId

        if (importRunInfo.isComplete) {
            logger.info(
                "BrandBulkProductsChunkImportJobHandler ran for previously completed DbCatalogsBulkProductImportRun[$importRunId]",
            )
            return JobRun.skip("DbCatalogsBulkProductImportRun[$importRunId] is already COMPLETE")
        }

        val productSheetName = bulkUploaderLocalizedStrings.getProducts(job.localeKey)
        val missingSheetMessage =
            "Could not get file validated sheet for $documentId for DbCatalogsBulkProductImportRun[$importRunId]"
        val fileValidatedProductSheet = try {
            productSheetStore.getFileValidatedSheet(documentId, productSheetName)
        } catch (exception: Exception) {
            return JobRun.retry(missingSheetMessage, exception)
        } ?: return JobRun.retry(missingSheetMessage)

        val identifierRowExtractionResult = try {
            productSheetExtractor.extractIdentifierRow(fileValidatedProductSheet, importRunInfo.importType)
        } catch (exception: Exception) {
            val message = "Could not extract identifier row from file validated sheet of $documentId " +
                "for DbCatalogsBulkProductImportRun[$importRunId]"
            return JobRun.retry(message, exception)
        }

        val identifierRow = when (identifierRowExtractionResult) {
            is ProductSheetExtractor.ExtractionResult.Success -> identifierRowExtractionResult.value
            is ProductSheetExtractor.ExtractionResult.Error -> {
                val englishMessage = identifierRowExtractionResult.error.englishMessage
                logger.warn(
                    "Could not extract identifier row from file validated sheet of $documentId " +
                        "for DbCatalogsBulkProductImportRun[$importRunId]: $englishMessage",
                )
                return handleKnownFileLevelError(
                    identifierRowExtractionResult.error,
                    runToken,
                    job.batchOperationToken,
                )
            }
        }

        val importLogger = sheetLoggerFactory.create(runToken, bufferRowNotes = false)
        return validatedSheetChunker.chunkAndPublish(
            context = importRunInfo.toChunkContext(job),
            unvalidatedProductSheet = fileValidatedProductSheet,
            identifierRow = identifierRow,
            importLogger = importLogger,
        )
    }

    override fun onDeadLettered(
        job: BrandBulkProductsChunkImportJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        val bulkError = BulkImportError(
            englishMessage = stringTranslator.get(
                localeKey = LocaleKey.ENGLISH,
                key = ERROR_READING_FILE_KEY,
            ),
            localizedMessage = stringTranslator.get(
                localeKey = job.localeKey,
                key = ERROR_READING_FILE_KEY,
            ),
            key = ERROR_READING_FILE_KEY,
            code = BulkImportIssueCodeInfo.codeForKey(ERROR_READING_FILE_KEY),
        )
        createFileErrorLog(batchOperationToken = job.batchOperationToken, error = bulkError)
        bulkProductImportStateTransitioner.markImportRunAsFailure(job.batchOperationToken, jobRun.message)

        return defaultMetricTags
    }

    private fun createRunFileErrorLog(runToken: Token<BULK_PRODUCT_IMPORT_RUN>, error: BulkImportError) {
        transactor.callPrimary { session -> importRunLogFactory.createFileErrorLog(session, runToken, error) }
    }

    private fun createFileErrorLog(batchOperationToken: Token<BATCH_OPERATION>, error: BulkImportError) {
        transactor.callPrimary { session ->
            val runToken = CatalogsBulkProductImportRunQueries.singleByBatchOperationTokenOrNull(session, batchOperationToken)?.token
                ?: return@callPrimary null

            importRunLogFactory.createFileErrorLog(session, runToken, error)
        }
    }

    private fun handleKnownFileLevelError(
        error: BulkImportError,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
    ): JobRun {
        createRunFileErrorLog(runToken, error)
        bulkProductImportStateTransitioner.markImportRunAsFailure(batchOperationToken, error.englishMessage)
        return JobRun.done(error.englishMessage)
    }
}
