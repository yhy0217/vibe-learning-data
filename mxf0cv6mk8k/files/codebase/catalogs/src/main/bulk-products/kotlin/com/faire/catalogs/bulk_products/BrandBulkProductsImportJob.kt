package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_SPLIT_BULK_IMPORT_JOBS_260911
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.errors.service.toBulkImportError
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.images.ImageFormulaCellResolver
import com.faire.catalogs.bulk_products.metrics.BrandBulkProductsLegacyImportMetric
import com.faire.catalogs.bulk_products.metrics.BrandBulkProductsLegacyImportMetric.Labels.IMPORT_TYPE
import com.faire.catalogs.bulk_products.metrics.BrandBulkProductsLegacyImportMetric.Labels.NEW_DESIGN
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductsImportRunInfo
import com.faire.catalogs.bulk_products.service.BrandBulkProductsValidatedSheetChunker
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.DeprecatedColumnException
import com.faire.catalogs.bulk_products.service.FileLevelValidator
import com.faire.catalogs.bulk_products.service.FileLevelValidator.ValidateResult
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.EntitySpecificMqJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_UPLOAD
import com.faire.core.session.seedMap
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.settings.Settings
import com.faire.xlsx.readers.ReadResult
import com.faire.xlsx.readers.SheetResult
import com.faire.xlsx.readers.XlsxReader
import com.google.inject.Key
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val ERROR_READING_FILE_KEY = "xlsx_bulk_uploader.error.error_reading_file"

private val logger = Logger.getLogger(BULK_PRODUCT_UPLOAD)

internal interface BrandBulkProductsSheetImportJob : EntitySpecificMqJob {
    val batchOperationToken: Token<BATCH_OPERATION>
    val localeKey: LocaleKey
    val submittedByUserToken: Token<USER>?
    val productCreationSource: ProductCreationSource?
    val brandToken: Token<BRAND>

    override fun currentUserEntity(): CurrentUserEntity {
        return CurrentUserEntity.Brand(brandToken)
    }

    override fun additionalSeedMapEntries(): Map<Key<*>, Any> {
        return localeKey.seedMap()
    }
}

internal data class BrandBulkProductsImportJob(
    override val batchOperationToken: Token<BATCH_OPERATION>,
    override val localeKey: LocaleKey,
    override val submittedByUserToken: Token<USER>? = null,
    override val brandToken: Token<BRAND>,
    override val productCreationSource: ProductCreationSource?,
) : BrandBulkProductsSheetImportJob {
    fun toChunkImportJob(): BrandBulkProductsChunkImportJob {
        return BrandBulkProductsChunkImportJob(
            batchOperationToken = batchOperationToken,
            localeKey = localeKey,
            submittedByUserToken = submittedByUserToken,
            brandToken = brandToken,
            productCreationSource = productCreationSource,
        )
    }
}

@Singleton
@TagProductArea(BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsImportJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore,
    private val fileLevelValidator: FileLevelValidator,
    private val productSheetExtractor: ProductSheetExtractor,
    private val importRunLogFactory: DbBulkProductImportRunLogFactory,
    private val jobPublisher: JobPublisher,
    private val bulkProductImportStateTransitioner: BulkProductImportStateTransitioner,
    private val stringTranslator: StringTranslator,
    private val xlsxReader: XlsxReader,
    private val productSheetStore: ProductSheetStore,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val settings: Settings,
    private val sheetLoggerFactory: SheetLogger.Factory,
    private val validatedSheetChunker: BrandBulkProductsValidatedSheetChunker,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
    private val bulkProductUploadPeteRecorder: BulkProductUploadPeteRecorder,
) : JobHandler<BrandBulkProductsImportJob> {

    override fun handle(job: BrandBulkProductsImportJob): JobRun {
        // Set the job as in progress, get some info to process the upload
        val importRunInfo = transactor.callPrimary { session ->
            BrandBulkProductsImportRunInfo.loadAndMarkInProgress(session, job.batchOperationToken)
        } ?: return JobRun.abort("Could not find DbCatalogsBulkProductImportRun for DbBatchOperation[${job.batchOperationToken}]")

        val importRunId = importRunInfo.importRunId
        val runToken = importRunInfo.runToken
        val documentId = importRunInfo.documentId

        if (importRunInfo.isComplete) {
            logger.info("BrandBulkProductsImportJobHandler ran for previously finished DbCatalogsBulkProductImportRun[$importRunId]")
            return JobRun.skip("DbCatalogsBulkProductImportRun[$importRunId] has already finished this pass")
        }

        // Read the file from S3, convert to our data-types
        val readResult = try {
            val inputStream = checkNotNull(brandBulkProductsFileStore.getFromS3(documentId)) {
                "Could not get input stream from S3 for $documentId"
            }
            val readStoredResultWhenFormulaFails = llmBulkUploadAndActionsExperiment.isEnabled(job.brandToken)
            inputStream.use { stream ->
                xlsxReader.readSheetsFromInputStream(
                    inputStream = stream,
                    readStoredResultWhenFormulaFails = readStoredResultWhenFormulaFails,
                    keepFormulaText = readStoredResultWhenFormulaFails,
                )
            }
        } catch (exception: Exception) {
            // retry if there was an uncaught exception while reading the file from S3
            val message = "Could not parse $documentId for DbCatalogsBulkProductImportRun[$importRunId]"
            return JobRun.retry(message, exception)
        }

        // If a known error occurs during parsing, mark the import as complete and don't retry
        val sheetResults = when (readResult) {
            is ReadResult.Success -> readResult.sheetResults
            is ReadResult.FileError -> {
                val bulkImportError = readResult.error.toBulkImportError(stringTranslator)
                val englishMessage = bulkImportError.englishMessage
                logger.warn("Could not parse $documentId for DbCatalogsBulkProductImportRun[$importRunId]: $englishMessage")
                return handleKnownFileLevelError(bulkImportError, runToken, job.batchOperationToken)
            }
        }

        val productSheetName = bulkUploaderLocalizedStrings.getProducts(job.localeKey)
        val productSheetResult = sheetResults.firstOrNull { it.sheetName.equals(productSheetName, ignoreCase = true) }
            ?: return handleKnownFileLevelError(
                error = stringTranslator.getError(
                    "xlsx_bulk_uploader.error.missing_product_sheet",
                    productSheetName,
                    stringTranslator.getLanguageName(language = job.localeKey.language).capitalize(),
                ),
                runToken = runToken,
                batchOperationToken = job.batchOperationToken,
            )

        val readProductSheet = when (productSheetResult) {
            is SheetResult.Success -> productSheetResult.sheet
            is SheetResult.Error -> return handleKnownFileLevelError(
                productSheetResult.error.toBulkImportError(stringTranslator),
                runToken,
                job.batchOperationToken,
            )
        }

        // try to extract the identifier row from product sheet
        val identifierRowExtractionResult = try {
            productSheetExtractor.extractIdentifierRow(readProductSheet, importRunInfo.importType)
        } catch (exception: Exception) {
            // Retry if there's an uncaught exception during validation and import
            val message = "Could not extract identifier row of $documentId for DbCatalogsBulkProductImportRun[$importRunId]"
            return JobRun.retry(message, exception)
        }

        val extractedIdentifierRow = (identifierRowExtractionResult as? ProductSheetExtractor.ExtractionResult.Success)?.value
        val resolution = ImageFormulaCellResolver.resolve(readProductSheet, extractedIdentifierRow)
        val unvalidatedProductSheet = when (resolution) {
            is ImageFormulaCellResolver.Result.Success -> {
                if (resolution.formulaCellCount > 0) {
                    bulkProductUploadPeteRecorder.recordImageFormulaCells(
                        brandToken = importRunInfo.brandToken,
                        runToken = importRunInfo.runToken,
                        batchOperationToken = job.batchOperationToken,
                        passMode = importRunInfo.passMode,
                        formulaCellCount = resolution.formulaCellCount,
                        resolvedCount = resolution.resolvedCount,
                    )
                }
                resolution.sheet
            }
            is ImageFormulaCellResolver.Result.Error -> return handleKnownFileLevelError(
                resolution.error.toBulkImportError(stringTranslator),
                runToken,
                job.batchOperationToken,
            )
        }

        // If a known error occurs during extraction, mark the import as complete and don't retry
        val identifierRow = when (identifierRowExtractionResult) {
            is ProductSheetExtractor.ExtractionResult.Success -> identifierRowExtractionResult.value
            is ProductSheetExtractor.ExtractionResult.Error -> {
                val englishMessage = identifierRowExtractionResult.error.englishMessage
                logger.warn(
                    "Could not extract identifier row of $documentId for DbCatalogsBulkProductImportRun[$importRunId]: $englishMessage",
                )
                return handleKnownFileLevelError(identifierRowExtractionResult.error, runToken, job.batchOperationToken)
            }
        }

        // Try to validate the product sheet
        val fileValidationResult = try {
            fileLevelValidator.validate(importRunInfo.importType, unvalidatedProductSheet, identifierRow)
        } catch (e: DeprecatedColumnException) {
            createRunFileErrorLog(runToken, e.error)
            bulkProductImportStateTransitioner.markImportRunAsFailure(job.batchOperationToken, e.message)
            return JobRun.done(e.message)
        } catch (exception: Exception) {
            // Retry if there's an uncaught exception during validation and import
            val message = "Could not validate $documentId for DbCatalogsBulkProductImportRun[$importRunId]"
            return JobRun.retry(message, exception)
        }

        val newDesign = !identifierRow.cells.map { it.value }.contains(ProductColumnIdentifier.SELLING_METHOD.value)
        BrandBulkProductsLegacyImportMetric.increment(
            IMPORT_TYPE withValue importRunInfo.importType,
            NEW_DESIGN withValue newDesign,
        )

        if (fileValidationResult.warning != null) {
            createWarningLog(runToken, fileValidationResult.warning.rowNumber, fileValidationResult.warning.error)
        }

        // If a known error occurs during validation, mark the import as complete and don't retry
        val fileValidatedProductSheet = when (fileValidationResult) {
            is ValidateResult.Success -> fileValidationResult.productSheet
            is ValidateResult.Error -> {
                val englishMessage = fileValidationResult.error.englishMessage
                logger.warn("Could not validate $documentId for DbCatalogsBulkProductImportRun[$importRunId]: $englishMessage")
                return handleKnownFileLevelError(fileValidationResult.error, runToken, job.batchOperationToken)
            }
        }

        if (settings.get(job.brandToken, ENABLE_SPLIT_BULK_IMPORT_JOBS_260911)) {
            try {
                productSheetStore.saveFileValidatedSheet(fileValidatedProductSheet, documentId)
            } catch (exception: Exception) {
                val message = "Could not save file validated sheet for $documentId for DbCatalogsBulkProductImportRun[$importRunId]"
                return JobRun.retry(message, exception)
            }

            jobPublisher.publish(job.toChunkImportJob())
            return JobRun.done()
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
        job: BrandBulkProductsImportJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        // onDeadLettered is run outside of the context of a job and is currently not aware of the seedMap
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

    private fun createRunFileErrorLog(bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>, error: BulkImportError) {
        transactor.callPrimary { session -> importRunLogFactory.createFileErrorLog(session, bulkProductImportRunToken, error) }
    }

    private fun createFileErrorLog(batchOperationToken: Token<BATCH_OPERATION>, error: BulkImportError) {
        transactor.callPrimary { session ->
            val runToken = CatalogsBulkProductImportRunQueries.singleByBatchOperationTokenOrNull(session, batchOperationToken)?.token
                ?: return@callPrimary null

            importRunLogFactory.createFileErrorLog(session, runToken, error)
        }
    }

    private fun createWarningLog(
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rowNumber: Int,
        error: BulkImportError,
    ) {
        transactor.callPrimary { session ->
            importRunLogFactory.createRowWarningLog(
                session = session,
                bulkProductImportRunToken = bulkProductImportRunToken,
                rowNumber = rowNumber,
                statusMessage = error.localizedMessage,
                englishStatusMessage = error.englishMessage,
                errorCode = error.code,
            )
        }
    }

    private fun handleKnownFileLevelError(
        error: BulkImportError,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
    ): JobRun {
        // onDeadLettered will not be called because the job is not retried
        createRunFileErrorLog(runToken, error)
        bulkProductImportStateTransitioner.markImportRunAsFailure(batchOperationToken, error.englishMessage)
        return JobRun.done(error.englishMessage)
    }
}
