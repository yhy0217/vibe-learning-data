package com.faire.catalogs.bulk_products.annotated_workbook.service

import com.amazonaws.SdkClientException
import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.gone
import com.faire.api.ApiException.Companion.notFound
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.metrics.AnnotatedFileExportDurationMetric
import com.faire.catalogs.bulk_products.metrics.AnnotatedFileExportMetric
import com.faire.catalogs.bulk_products.metrics.AnnotatedFileExportMetric.Outcome
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.catalogs.bulk_products.service.toIssues
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.time.Clock.TimedResult
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.settings.Settings
import com.google.common.base.Stopwatch
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val LOG_PAGE_SIZE = 1_000
private const val NO_ROWS_SELECTED_MESSAGE = "Select at least one row or issue code to download"
private const val ANNOTATED_FILE_EXPIRED_MESSAGE = "The original file of this upload has expired"

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Builds a copy of a bulk upload's original file, downloaded from S3, with each row's import result and issues
 * added from the run's logs in the database, so the brand can fix those rows and re-upload the same file.
 */
@Singleton
internal class AnnotatedWorkbookExporter @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val annotatedWorkbookLabelsProvider: AnnotatedWorkbookLabelsProvider,
    private val annotatedWorkbookOriginalDownloader: AnnotatedWorkbookOriginalDownloader,
) {
    fun isAvailable(brandToken: Token<BRAND>, run: BulkProductImportRun?): Boolean {
        val documentId = run?.documentId ?: return false
        if (!isRunEligible(brandToken, run.status)) return false
        return try {
            brandBulkProductsFileStore.getObjectSizeInS3(documentId) != null
        } catch (exception: SdkClientException) {
            logger.warn(exception, "Could not read the size of bulk upload original $documentId")
            false
        }
    }

    fun export(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        request: BulkProductImportRunAnnotatedFileRequest,
    ): AnnotatedFileExport {
        if (!AnnotatedRowResolver.hasRowSelection(request)) throw badRequest(NO_ROWS_SELECTED_MESSAGE)
        val run = findEligibleRun(brandToken, runToken)
        val stopwatch = clock.createStopwatch()
        return countingFailures {
            val originalSize = brandBulkProductsFileStore.getObjectSizeInS3(run.documentId) ?: throw expired(runToken)
            if (originalSize > settings.get(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES)) return@countingFailures tooLarge()
            val maxRowNumber = settings.get(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_ROWS)
            val rowLogs = loadRowLogs(run.id, maxRowNumber) ?: return@countingFailures tooLarge()
            val annotated = buildAnnotatedFile(brandToken, runToken, run, rowLogs, request)
            recordDuration(stopwatch)
            AnnotatedFileExport.Generated(annotated)
        }
    }

    fun exportWithoutSizeGuard(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        request: BulkProductImportRunAnnotatedFileRequest,
    ): ByteArray {
        val run = findEligibleRun(brandToken, runToken)
        return countingFailures {
            val rowLogs = rowLogPages(run.id).flatMap { page -> page.mapNotNull { it.rowLog } }.toList()
            buildAnnotatedFile(brandToken, runToken, run, rowLogs, request)
        }
    }

    private inline fun <T> countingFailures(block: () -> T): T {
        return try {
            block()
        } catch (exception: Exception) {
            if (exception !is ApiException) {
                AnnotatedFileExportMetric.increment(AnnotatedFileExportMetric.Labels.OUTCOME withValue Outcome.FAILED)
            }
            throw exception
        }
    }

    private fun recordDuration(stopwatch: Stopwatch) {
        AnnotatedFileExportDurationMetric.recordExecutionTime(TimedResult(Unit, stopwatch.elapsed()))
    }

    private fun findEligibleRun(brandToken: Token<BRAND>, runToken: Token<BULK_PRODUCT_IMPORT_RUN>): ExportedRun {
        val run = transactor.callReplicaReadOnly { session ->
            ExportedRun(CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(session, runToken, brandToken))
        }
        if (!isRunEligible(brandToken, run.status)) {
            throw notFound(entityToken = runToken, message = "No annotated file for bulk product import run ${runToken.id}")
        }
        return run
    }

    private fun buildAnnotatedFile(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        run: ExportedRun,
        rowLogs: List<ImportRowLog>,
        request: BulkProductImportRunAnnotatedFileRequest,
    ): ByteArray {
        val original = annotatedWorkbookOriginalDownloader.download(run.documentId) ?: throw expired(runToken)

        val localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)
        val rows = AnnotatedRowResolver.combineLogsByRow(rowLogs)
        val rowSelection = AnnotatedRowSelection(
            rowNumbers = AnnotatedRowResolver.selectedRowNumbers(request, rows),
            productNameColumnIdentifiers = productNameColumnIdentifiers(localeKey),
        )
        val content = AnnotatedWorkbookContent(
            productSheetName = bulkUploaderLocalizedStrings.getProducts(localeKey),
            rows = rows,
            fileIssues = loadFileIssues(runToken),
            resultForRowsWithoutOutcome = if (run.type == VALIDATION_ONLY) null else ImportRowResult.NOT_PROCESSED,
            rowSelection = rowSelection,
        )
        val annotated = AnnotatedWorkbookGenerator.addImportResults(
            original.inputStream(),
            content,
            annotatedWorkbookLabelsProvider.get(localeKey),
        )
        AnnotatedFileExportMetric.increment(AnnotatedFileExportMetric.Labels.OUTCOME withValue Outcome.GENERATED)
        return annotated
    }

    private fun isRunEligible(brandToken: Token<BRAND>, status: ImportStatus?): Boolean {
        return settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) && status == COMPLETE
    }

    private fun loadRowLogs(runId: Id<DbCatalogsBulkProductImportRun>, maxRowNumber: Int): List<ImportRowLog>? {
        val rowLogs = mutableListOf<ImportRowLog>()
        for (page in rowLogPages(runId)) {
            if ((page.maxOfOrNull { it.rowNumber ?: 0 } ?: 0) > maxRowNumber) return null
            rowLogs += page.mapNotNull { it.rowLog }
        }
        return rowLogs
    }

    private fun rowLogPages(runId: Id<DbCatalogsBulkProductImportRun>): Sequence<List<PagedRowLog>> = sequence {
        var lastLog: PagedRowLog? = null
        do {
            val lastRowNumber = lastLog?.let { checkNotNull(it.rowNumber) { "Import run $runId has a row log without a row number" } }
            val lastId = lastLog?.id
            val page = transactor.callReplicaReadOnly { session ->
                CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
                    session = session,
                    importRunId = runId,
                    limit = LOG_PAGE_SIZE,
                    lastRowNum = lastRowNumber,
                    lastId = lastId,
                    fileLevelNotesAtRunLevel = true,
                ).map { PagedRowLog(it) }
            }
            yield(page)
            lastLog = page.lastOrNull()
        } while (page.size == LOG_PAGE_SIZE)
    }

    private fun loadFileIssues(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): List<BulkProductImportIssue> {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findRunLevelLogsByBulkProductImportRun(
                session = session,
                importRunToken = runToken,
                fileLevelNotesAtRunLevel = true,
            ).flatMap { it.toIssues() }
        }
    }

    private fun productNameColumnIdentifiers(localeKey: LocaleKey): Set<String> {
        return setOfNotNull(
            LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(localeKey)?.value,
            PRODUCT_NAME.value,
        )
    }

    private fun expired(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Exception {
        AnnotatedFileExportMetric.increment(AnnotatedFileExportMetric.Labels.OUTCOME withValue Outcome.EXPIRED)
        return gone(message = ANNOTATED_FILE_EXPIRED_MESSAGE, entityToken = runToken)
    }

    private fun tooLarge(): AnnotatedFileExport {
        AnnotatedFileExportMetric.increment(AnnotatedFileExportMetric.Labels.OUTCOME withValue Outcome.TOO_LARGE)
        return AnnotatedFileExport.TooLarge
    }

    private class ExportedRun(run: DbCatalogsBulkProductImportRun) {
        val id: Id<DbCatalogsBulkProductImportRun> = run.id
        val documentId: String = run.documentId
        val status: ImportStatus = run.status
        val type: ImportType = run.type
    }

    private class PagedRowLog(log: DbCatalogsBulkProductImportRunLog) {
        val id: Id<DbCatalogsBulkProductImportRunLog> = log.id
        val rowNumber: Int? = log.rowNumber
        val rowLog: ImportRowLog? = rowNumber?.let {
            ImportRowLog(
                rowNumber = it,
                status = log.status,
                action = log.rootEntityAction,
                rootEntityToken = log.rootEntityToken,
                issues = log.toIssues(),
            )
        }
    }
}
