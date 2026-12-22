package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_SPLIT_BULK_IMPORT_JOBS_260911
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo.Companion.codeForKey
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.metrics.BrandBulkProductsLegacyImportMetric
import com.faire.catalogs.bulk_products.metrics.BrandBulkProductsLegacyImportMetric.Labels.IMPORT_TYPE
import com.faire.catalogs.bulk_products.metrics.BrandBulkProductsLegacyImportMetric.Labels.NEW_DESIGN
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductsChunkContext
import com.faire.catalogs.bulk_products.service.BrandBulkProductsValidatedSheetChunker
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.FileLevelValidator
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.inject.ActionScoper
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.events.EventSchemaTester
import com.faire.events.TestEventRecorder
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_FILE
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.xlsx.readers.XlsxReader
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.google.inject.Provider
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.apache.poi.ss.usermodel.FormulaError
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

private const val DOCUMENT_ID = "doc-import"
private const val PRODUCTS_SHEET = "Products"
private const val ERROR_READING_FILE_KEY = "xlsx_bulk_uploader.error.error_reading_file"
private const val INVALID_FILE_TYPE_KEY = "xlsx_bulk_uploader.error.invalid_file_type"
private const val ENGLISH_READ_ERROR = "Unexpected error reading file"
private const val FRENCH_READ_ERROR = "Erreur inattendue lors de la lecture du fichier"
private const val UNPARSABLE_CELL_KEY = "xlsx_bulk_uploader.error.unparsable_cell"
private const val OTHER_WORKBOOK_FORMULA = "'/Users/jean/Downloads/[prepacks.xlsx]Instructions'!\$B\$27"
private const val IMAGE_URL = "https://cdn.example.com/a.jpg"
private const val EXCEL_IMAGE_FORMULA = "_xlfn.IMAGE(\"$IMAGE_URL\",\"Front\")"
private const val IMAGE_FORMULA_CELLS_EVENT = "bulk_product_upload-image_formula_cells-success"

private object BrandBulkProductsImportJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<ColumnSetGeneratorProvider>().toInstance(BulkImportSheetTestSupport.columnSetGeneratorProvider())
                        bind<KeyColumnProvider>().toInstance(BulkImportSheetTestSupport.keyColumnProvider())
                        bind<BulkUploaderLocalizedStrings>()
                            .toInstance(BulkImportSheetTestSupport.bulkUploaderLocalizedStrings())
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsImportJobHandlerTest {
    @MiskTestModule
    private val module = BrandBulkProductsImportJobHandlerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var importRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject
    private lateinit var brandBulkProductsFileStore: BrandBulkProductsFileStore

    @Inject
    private lateinit var productSheetStore: ProductSheetStore

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    @Inject
    private lateinit var xlsxReader: XlsxReader

    @Inject
    private lateinit var fileLevelValidator: FileLevelValidator

    @Inject
    private lateinit var productSheetExtractor: ProductSheetExtractor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var eventSchemaTester: EventSchemaTester

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var peteRecorder: BulkProductUploadPeteRecorder

    @Inject
    private lateinit var actionScoper: ActionScoper

    private val failedRuns = mutableListOf<Pair<Token<BATCH_OPERATION>, String?>>()

    private val bulkProductImportStateTransitioner = mockk<BulkProductImportStateTransitioner> {
        every { markImportRunAsFailure(any(), any()) } answers {
            failedRuns += firstArg<Token<BATCH_OPERATION>>() to secondArg<String?>()
            true
        }
    }

    private val chunkedContexts = mutableListOf<BrandBulkProductsChunkContext>()
    private val chunkedSheets = mutableListOf<UnvalidatedSheet>()

    private val validatedSheetChunker = mockk<BrandBulkProductsValidatedSheetChunker> {
        every { chunkAndPublish(any(), any(), any(), any()) } answers {
            chunkedContexts += firstArg<BrandBulkProductsChunkContext>()
            chunkedSheets += secondArg<UnvalidatedSheet>()
            JobRun.done()
        }
    }

    private val handler by lazy { buildHandler() }

    private fun buildHandler(
        translator: StringTranslator = stringTranslator,
        llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment = mockk(relaxed = true),
        bulkProductUploadPeteRecorder: BulkProductUploadPeteRecorder = mockk(relaxed = true),
    ): BrandBulkProductsImportJobHandler {
        return BrandBulkProductsImportJobHandler(
            transactor = transactor,
            brandBulkProductsFileStore = brandBulkProductsFileStore,
            fileLevelValidator = fileLevelValidator,
            productSheetExtractor = productSheetExtractor,
            importRunLogFactory = importRunLogFactory,
            jobPublisher = jobPublisher,
            bulkProductImportStateTransitioner = bulkProductImportStateTransitioner,
            stringTranslator = translator,
            xlsxReader = xlsxReader,
            productSheetStore = productSheetStore,
            bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings,
            settings = settings,
            sheetLoggerFactory = mockk(relaxed = true),
            validatedSheetChunker = validatedSheetChunker,
            llmBulkUploadAndActionsExperiment = llmBulkUploadAndActionsExperiment,
            bulkProductUploadPeteRecorder = bulkProductUploadPeteRecorder,
        )
    }

    @Test
    fun `handle aborts when no import run exists for the batch operation`() {
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        val job = BrandBulkProductsImportJob(
            batchOperationToken = batchOperationToken,
            localeKey = LocaleKey.ENGLISH,
            brandToken = Token.generate<BRAND>(),
            productCreationSource = null,
        )

        val result = handler.handle(job)

        assertThat(result).isEqualTo(
            JobRun.abort("Could not find DbCatalogsBulkProductImportRun for DbBatchOperation[$batchOperationToken]"),
        )
    }

    @Test
    fun `handle skips a completed dry run without moving it back to in progress`() {
        val seeded = seedRun(mode = DRY_RUN)

        val result = handler.handle(seeded.job())

        assertThat(result).isEqualTo(
            JobRun.skip("DbCatalogsBulkProductImportRun[${seeded.importRunId}] has already finished this pass"),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, seeded.importRunId)
            assertThat(dbRun.status).isEqualTo(PENDING)
        }
    }

    @Test
    fun `handle retries when the uploaded file is missing from S3`() {
        val seeded = seedRun()

        val result = handler.handle(seeded.job())

        assertThat(result.state).isEqualTo(JobRun.retry().state)
        assertThat(result.message).isEqualTo("Could not parse $DOCUMENT_ID for DbCatalogsBulkProductImportRun[${seeded.importRunId}]")
        assertThat(result.cause?.message).isEqualTo("Could not get input stream from S3 for $DOCUMENT_ID")
        assertThat(fileErrorLogs(seeded.runToken)).isEmpty()
    }

    @Test
    fun `onDeadLettered logs a file error in the job locale and fails the run`() {
        val seeded = seedRun()
        val translator = mockk<StringTranslator> {
            every { get(localeKey = LocaleKey.ENGLISH, key = ERROR_READING_FILE_KEY) } returns ENGLISH_READ_ERROR
            every { get(localeKey = LocaleKey.FRENCH, key = ERROR_READING_FILE_KEY) } returns FRENCH_READ_ERROR
        }
        val job = seeded.job(localeKey = LocaleKey.FRENCH)
        val jobRun = JobRun.retry("Could not parse $DOCUMENT_ID")

        val metricTags = JobHandler.DeadLetterMetricTags(
            productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            jobPriority = JobPriority.LOW,
        )

        buildHandler(translator).onDeadLettered(job, jobRun, metricTags)

        with(fileErrorLogs(seeded.runToken).single()) {
            assertThat(statusMessage).isEqualTo(FRENCH_READ_ERROR)
            assertThat(englishStatusMessage).isEqualTo(ENGLISH_READ_ERROR)
            assertThat(errorCode).isEqualTo(codeForKey(ERROR_READING_FILE_KEY))
        }
        assertThat(failedRuns).containsExactly(seeded.batchOperationToken to jobRun.message)
    }

    @Test
    fun `handle fails the run with an invalid file type error for an empty file`() {
        val seeded = seedRun()
        brandBulkProductsFileStore.saveToS3(DOCUMENT_ID, ByteArrayInputStream(ByteArray(0)))

        val result = handler.handle(seeded.job())

        val log = fileErrorLogs(seeded.runToken).single()
        assertThat(log.errorCode).isEqualTo(codeForKey(INVALID_FILE_TYPE_KEY))
        assertThat(result).isEqualTo(JobRun.done(log.englishStatusMessage))
        assertThat(failedRuns).containsExactly(seeded.batchOperationToken to log.englishStatusMessage)
    }

    @Test
    fun `handle saves the validated sheet and publishes a chunk job when split jobs are enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_BULK_IMPORT_JOBS_260911, true)
        val seeded = seedRun()
        uploadSheet(listOf(PRODUCT_NAME, PRODUCT_DESCRIPTION), listOf("Thor Cape", "A cape"))
        val job = seeded.job()

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.publishedJobs<BrandBulkProductsChunkImportJob>()).containsExactly(job.toChunkImportJob())
        val fileValidatedDocumentId = productSheetStore.getFileValidatedDocumentId(DOCUMENT_ID)
        assertThat(s3Client.exists(productSheetStore.getBucketName(), fileValidatedDocumentId)).isTrue()
        assertThat(chunkedContexts).isEmpty()
    }

    @Test
    fun `handle chunks and publishes product jobs inline when split jobs are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_BULK_IMPORT_JOBS_260911, false)
        val seeded = seedRun()
        uploadSheet(listOf(PRODUCT_NAME, PRODUCT_DESCRIPTION), listOf("Thor Cape", "A cape"))

        val result = handler.handle(seeded.job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsChunkImportJob>()).isEqualTo(0)
        with(chunkedContexts.single()) {
            assertThat(importRunId).isEqualTo(seeded.importRunId)
            assertThat(documentId).isEqualTo(DOCUMENT_ID)
        }
    }

    @Test
    fun `handle counts a sheet with a selling method column as the legacy design`() {
        val seeded = seedRun()
        uploadSheet(
            listOf(PRODUCT_NAME, PRODUCT_DESCRIPTION, SELLING_METHOD),
            listOf("Baby Yoda Blanket", "A blanket", "By the item"),
        )

        handler.handle(seeded.job())

        assertThatMetric(BrandBulkProductsLegacyImportMetric)
            .withLabels(
                IMPORT_TYPE withValue BULK_UPLOADER,
                NEW_DESIGN withValue false,
            )
            .hasCountOf(1)
    }

    @Test
    fun `handle counts a sheet without a selling method column as the new design`() {
        val seeded = seedRun()
        uploadSheet(listOf(PRODUCT_NAME, PRODUCT_DESCRIPTION), listOf("Baby Yoda Blanket", "A blanket"))

        handler.handle(seeded.job())

        assertThatMetric(BrandBulkProductsLegacyImportMetric)
            .withLabels(
                IMPORT_TYPE withValue BULK_UPLOADER,
                NEW_DESIGN withValue true,
            )
            .hasCountOf(1)
    }

    @Test
    fun `handle imports the stored result of a formula POI can't evaluate when LLM bulk upload is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_BULK_IMPORT_JOBS_260911, false)
        val seeded = seedRun()
        uploadSheetWithOtherWorkbookDescription()
        val experiment = LlmBulkUploadAndActionsTestSupport.withLlmBulkUploadAndActions(seeded.brandToken, enabled = true)

        val result = buildHandler(llmBulkUploadAndActionsExperiment = experiment).handle(seeded.job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(chunkedSheets.single().rows.last().cells.map { it.value }).containsExactly("Thor Cape", "A cape")
        assertThat(fileErrorLogs(seeded.runToken)).isEmpty()
    }

    @Test
    fun `handle fails the run on a formula POI can't evaluate when LLM bulk upload is disabled`() {
        val seeded = seedRun()
        uploadSheetWithOtherWorkbookDescription()
        val experiment = LlmBulkUploadAndActionsTestSupport.withLlmBulkUploadAndActions(seeded.brandToken, enabled = false)

        val result = buildHandler(llmBulkUploadAndActionsExperiment = experiment).handle(seeded.job())

        val log = fileErrorLogs(seeded.runToken).single()
        assertThat(log.errorCode).isEqualTo(codeForKey(UNPARSABLE_CELL_KEY))
        assertThat(result).isEqualTo(JobRun.done(log.englishStatusMessage))
        assertThat(failedRuns).containsExactly(seeded.batchOperationToken to log.englishStatusMessage)
        assertThat(chunkedSheets).isEmpty()
    }

    @ParameterizedTest
    @CsvSource("PRODUCT_IMAGES, true, true", "PRODUCT_IMAGES, false, false", "PRODUCT_DESCRIPTION, true, false")
    fun `handle reads an image formula as its URL only in an image column when LLM bulk upload is enabled`(
        formulaColumn: ProductColumnIdentifier,
        enabled: Boolean,
        importsUrl: Boolean,
    ) {
        assertImageFormulaImport(formulaColumn, enabled, importsUrl)
    }

    private fun assertImageFormulaImport(formulaColumn: ProductColumnIdentifier, enabled: Boolean, importsUrl: Boolean) {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_BULK_IMPORT_JOBS_260911, false)
        chunkedSheets.clear()
        val seeded = seedRun()
        uploadSheetWithImageFormula(formulaColumn)
        val experiment = LlmBulkUploadAndActionsTestSupport.withLlmBulkUploadAndActions(seeded.brandToken, enabled = enabled)
        eventSchemaTester.createEventSchemaDynamoTable()
        eventSchemaTester.createEventSchema(
            productArea = ProductArea.BULK_PRODUCT_UPLOAD.name,
            eventKey = IMAGE_FORMULA_CELLS_EVENT,
            parameters = listOf(),
        )

        val handler = buildHandler(
            llmBulkUploadAndActionsExperiment = experiment,
            bulkProductUploadPeteRecorder = peteRecorder,
        )
        val job = seeded.job()
        val result = actionScoper.with(job.additionalSeedMapEntries()) { handler.handle(job) }

        if (importsUrl) {
            assertThat(result).isEqualTo(JobRun.done())
            assertThat(chunkedSheets.single().rows.last().cells.map { it.value }).containsExactly("Thor Cape", IMAGE_URL)
            assertThat(fileErrorLogs(seeded.runToken)).isEmpty()
            val event = eventRecorder.pollForEventRecord(pollPeriodInMillis = 5_000) {
                it.eventKey == IMAGE_FORMULA_CELLS_EVENT && it.parameters?.getOrNull(1) == seeded.runToken.id
            }
            assertThat(event.parameters).containsExactly(
                seeded.brandToken.id,
                seeded.runToken.id,
                COMMIT.name,
                "1",
                "1",
                seeded.batchOperationToken.id,
            )
        } else {
            val log = fileErrorLogs(seeded.runToken).single()
            assertThat(log.errorCode).isEqualTo(codeForKey(UNPARSABLE_CELL_KEY))
            assertThat(result).isEqualTo(JobRun.done(log.englishStatusMessage))
            assertThat(failedRuns).contains(seeded.batchOperationToken to log.englishStatusMessage)
            assertThat(chunkedSheets).isEmpty()
        }
    }

    private fun fileErrorLogs(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): List<FileErrorLog> {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findRunLevelLogsByBulkProductImportRun(
                session = session,
                importRunToken = runToken,
                fileLevelNotesAtRunLevel = false,
            )
                .filter { it.status == ERROR_INVALID_FILE }
                .map { FileErrorLog(it.statusMessage, it.englishStatusMessage, it.errorCode) }
        }
    }

    private fun uploadSheet(identifiers: List<ProductColumnIdentifier>, productRow: List<String>) {
        uploadProductsSheet(identifiers) { writeRow(3, productRow) }
    }

    private fun uploadSheetWithOtherWorkbookDescription() {
        uploadProductsSheet(listOf(PRODUCT_NAME, PRODUCT_DESCRIPTION)) {
            createRow(3).apply {
                createCell(0).setCellValue("Thor Cape")
                createCell(1).apply {
                    cellFormula = OTHER_WORKBOOK_FORMULA
                    setCellValue("A cape")
                }
            }
        }
    }

    private fun uploadSheetWithImageFormula(formulaColumn: ProductColumnIdentifier) {
        uploadProductsSheet(listOf(PRODUCT_NAME, formulaColumn)) {
            createRow(3).apply {
                createCell(0).setCellValue("Thor Cape")
                createCell(1).apply {
                    cellFormula = EXCEL_IMAGE_FORMULA
                    setCellErrorValue(FormulaError.VALUE.code)
                }
            }
        }
    }

    private fun uploadProductsSheet(identifiers: List<ProductColumnIdentifier>, writeProductRow: Sheet.() -> Unit) {
        val bytes = XSSFWorkbook().use { workbook ->
            workbook.createSheet(PRODUCTS_SHEET).apply {
                writeRow(0, identifiers.map { it.name })
                writeRow(1, identifiers.map { "Mandatory" })
                writeRow(2, identifiers.map(ProductColumnIdentifier::value))
                writeProductRow()
            }
            val output = ByteArrayOutputStream()
            workbook.write(output)
            output.toByteArray()
        }
        brandBulkProductsFileStore.saveToS3(DOCUMENT_ID, ByteArrayInputStream(bytes))
    }

    private fun Sheet.writeRow(rowIndex: Int, values: List<String>) {
        val row = createRow(rowIndex)
        for ((columnIndex, value) in values.withIndex()) { row.createCell(columnIndex).setCellValue(value) }
    }

    private fun seedRun(mode: Mode = COMMIT): SeededRun {
        val brandToken = brandBuilderProvider.get().build().token
        return transactor.callPrimary { session ->
            val userToken = checkNotNull(BrandQueries.findByToken(session, brandToken).ownerUserToken)
            val dbBatchOperation = dbBatchOperationFactory.create(session, userToken)
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = Token.generate<BULK_PRODUCT_IMPORT_RUN>(),
                documentId = DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperation.token,
                mode = mode,
            )
            SeededRun(dbRun.id, dbRun.token, dbBatchOperation.token, brandToken)
        }
    }

    private data class FileErrorLog(
        val statusMessage: String?,
        val englishStatusMessage: String?,
        val errorCode: BulkProductImportIssue.Code?,
    )

    private data class SeededRun(
        val importRunId: Id<DbCatalogsBulkProductImportRun>,
        val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        val batchOperationToken: Token<BATCH_OPERATION>,
        val brandToken: Token<BRAND>,
    ) {
        fun job(localeKey: LocaleKey = LocaleKey.ENGLISH): BrandBulkProductsImportJob {
            return BrandBulkProductsImportJob(
                batchOperationToken = batchOperationToken,
                localeKey = localeKey,
                brandToken = brandToken,
                productCreationSource = null,
            )
        }
    }
}
