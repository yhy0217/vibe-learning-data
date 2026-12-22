package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunkProcessor
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.ExpressQueueProductGroupImportJob
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductGroupImportJob
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRowChunk
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.N41_LINESHEET
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.BulkProductImportRun.ImportStatus as RunStatus

private const val PRODUCT_NAME = "Matte Leggings"
private const val NOTE = "Saved as Draft: missing prices"
private val NOTE_WARNING = BulkImportError(englishMessage = NOTE, localizedMessage = NOTE)
private const val LOG_LIMIT = 100
private const val DOCUMENT_ID = "doc-previous-pass"
private const val PROCESSING_ERROR = "Catalogs unavailable"
private const val IMPORT_LOGGER_ARG = 6
private const val ASSIGNED_IMAGES_ARG = 9
private val ASSIGNED_IMAGES = listOf(
    AssignedImage(
        key = "bc-01.jpg",
        rowNumber = 2,
        slot = AssignedImage.PRODUCT_SLOT,
        matcherName = "SKU",
        stayDraft = false,
    ),
)

private object ProductGroupImportJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductGroupImportJobHandlerTest {
    @MiskTestModule
    private val module = ProductGroupImportJobHandlerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var importRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var jobPublisher: TestJobPublisher

    private val transitioner = mockk<BulkProductImportStateTransitioner>(relaxed = true)

    private val stringTranslator: StringTranslator = mockk(relaxed = true)

    private val productSheetStore: ProductSheetStore = mockk {
        every { getProductSheet(any(), any()) } returns mockk<UnvalidatedSheet>()
    }

    private val processor = mockk<BulkProductsSheetProductChunkProcessor>()

    private var processedChunkCount = 0

    private val parserDropInvalidOptionalCellsFlags = mutableListOf<Boolean>()

    private val sheetLoggerFactory = object : SheetLogger.Factory {
        override fun create(runToken: Token<BULK_PRODUCT_IMPORT_RUN>, bufferRowNotes: Boolean): SheetLogger {
            return SheetLogger(
                runToken = runToken,
                bufferRowNotes = bufferRowNotes,
                transactor = transactor,
                importRunLogFactory = importRunLogFactory,
                stringTranslator = stringTranslator,
                sharedErrorSheetArgsResolver = mockk { every { resolve(any(), any()) } returns null },
            )
        }
    }

    private val handler by lazy {
        ProductGroupImportJobHandler(
            productsEditorSheetProductChunkProcessor = processor,
            bulkProductImportStateTransitioner = transitioner,
            transactor = transactor,
            jobPublisher = jobPublisher,
            sheetLoggerFactory = sheetLoggerFactory,
            productSheetStore = productSheetStore,
            productSheetExtractor = mockk {
                every { extractIdentifierRow(any(), any()) } returns ProductSheetExtractor.ExtractionResult.Success(mockk())
            },
            productSheetParser = mockk {
                every { validateAndParse(any(), any(), any(), any(), any()) } answers {
                    parserDropInvalidOptionalCellsFlags += arg<Boolean>(4)
                    SheetParser.ParsedSheet(mockk(), listOf())
                }
            },
            productsEditorRowChunkConverter = mockk {
                every { toProductOrOptionDataRowChunks(any(), any(), any()) } returns listOf(
                    ProductOrOptionDataRowChunk(key = PRODUCT_NAME, productOrOptionDataRows = listOf(row)),
                )
            },
            bulkProductsSheetProductChunker = mockk(relaxed = true),
            stringTranslator = stringTranslator,
            settings = settings,
        )
    }

    private val row = ProductOrOptionDataRow(
        rowNumber = 2,
        productOrOptionData = ProductOrOptionData(name = PRODUCT_NAME),
        rowGroupHasErrors = false,
    )

    @Test
    fun `handle skips a chunk from a previous pass without processing it`() {
        val job = seedChunkJobFromPreviousPass()

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.skip("Chunk belongs to a previous bulk import pass"))
    }

    @Test
    fun `onDeadLettered ignores a chunk from a previous pass`() {
        val job = seedChunkJobFromPreviousPass()
        val defaultMetricTags = mockk<JobHandler.DeadLetterMetricTags>()

        val metricTags = handler.onDeadLettered(job, JobRun.abort("dead lettered"), defaultMetricTags)

        assertThat(metricTags).isSameAs(defaultMetricTags)
        assertThat(findLogStatuses(job.importRunId)).isEmpty()
    }

    @Test
    fun `handle skips a chunk when the run is complete`() {
        processorWritesNoteForSavedGroup()
        val job = seedJobWithBatchItem(COMPLETE)

        assertThat(handler.handle(job)).isEqualTo(
            JobRun.skip("Chunk's bulk import run is no longer in progress (status=COMPLETE)"),
        )
        assertThat(processedChunkCount).isEqualTo(0)
        assertClosedRunItemUntouched(job)
    }

    @Test
    fun `onDeadLettered ignores a chunk when the run is complete`() {
        val job = seedJobWithBatchItem(COMPLETE)
        val tags = deadLetterMetricTags()

        assertThat(handler.onDeadLettered(job, JobRun.abort("dead lettered"), tags)).isSameAs(tags)
        assertClosedRunItemUntouched(job)
    }

    @Test
    fun `does not publish a second ordering job when another worker closes the run`() {
        processorWritesNoteForSavedGroup()
        val job = seedJobWithBatchItem(IN_PROGRESS)
        val orderingJob = OrderProductsJob(job.importRunId)
        every { transitioner.jobCompleted(job.batchOperationToken, job.chunkMetadata, false) } answers {
            transactor.callPrimary { session ->
                val dbRun = CatalogsBulkProductImportRunQueries.findById(session, job.importRunId)
                dbRun.status = COMPLETE
                BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                    session,
                    job.batchOperationToken,
                    job.chunkMetadata.getKeyForBatchOperationItem(),
                ).fail(clock, "Completed by another worker")
            }
            jobPublisher.publish(orderingJob)
        }
        every { transitioner.markImportRunAsSuccess(job.importRunId, job.batchOperationToken) } returns COMPLETE

        assertThat(handler.handle(job)).isEqualTo(JobRun.done())
        assertThat(processedChunkCount).isEqualTo(1)
        assertThat(jobPublisher.publishedJobs<OrderProductsJob>()).containsExactly(orderingJob)
    }

    @Test
    fun `a re-validated dry run writes its notes again once per pass`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        processorWritesNoteForSavedGroup()
        val firstPassJob = seedJob(mode = DRY_RUN)

        val firstPassResults = List(2) { handler.handle(firstPassJob) }
        val firstPassStatuses = findLogStatuses(firstPassJob.importRunId)
        val secondPassJob = startNewPass(firstPassJob)
        val secondPassResults = List(2) { handler.handle(secondPassJob) }

        assertThat(firstPassResults).containsExactly(JobRun.done(), JobRun.skip("Chunk already processed"))
        assertThat(firstPassStatuses).containsExactly(ROW_WARNING)
        assertThat(secondPassResults).containsExactly(JobRun.done(), JobRun.skip("Chunk already processed"))
        assertThat(findLogStatuses(secondPassJob.importRunId)).containsExactly(ROW_WARNING)
        assertThat(processedChunkCount).isEqualTo(2)
    }

    @Test
    fun `a chunk from a previous pass writes nothing, held notes included`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        processorWritesNoteForSavedGroup()
        val firstPassJob = seedJob(mode = DRY_RUN)
        startNewPass(firstPassJob)

        val result = handler.handle(firstPassJob)
        handler.onDeadLettered(firstPassJob, JobRun.abort("dead lettered"), deadLetterMetricTags())

        assertThat(result).isEqualTo(JobRun.skip("Chunk belongs to a previous bulk import pass"))
        assertThat(findLogStatuses(firstPassJob.importRunId)).isEmpty()
        assertThat(processedChunkCount).isEqualTo(0)
    }

    @Test
    fun `drops invalid optional cells at parse when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        processorWritesNoteForSavedGroup()

        handler.handle(seedJob())

        assertThat(parserDropInvalidOptionalCellsFlags).containsExactly(true)
    }

    @Test
    fun `keeps failing invalid optional cells at parse when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        processorWritesNoteForSavedGroup()

        handler.handle(seedJob())

        assertThat(parserDropInvalidOptionalCellsFlags).containsExactly(false)
    }

    @Test
    fun `with the setting on a note logged before a failure is dropped and the retry processes the chunk`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        processorLogsNoteThenFails()
        val job = seedJob()

        val results = List(2) { handler.handle(job) }

        assertThat(results.map { it.retry }).containsExactly(true, true)
        assertThat(findLogStatuses(job.importRunId)).isEmpty()
    }

    @Test
    fun `with the setting off a note logged before a failure is written and the retry skips the chunk`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        processorLogsNoteThenFails()
        val job = seedJob()

        val firstResult = handler.handle(job)
        val retryResult = handler.handle(job)

        assertThat(firstResult.retry).isTrue()
        assertThat(retryResult).isEqualTo(JobRun.skip("Chunk already processed"))
        assertThat(findLogStatuses(job.importRunId)).containsExactly(ROW_WARNING)
    }

    @Test
    fun `a retried chunk that already wrote a note is skipped`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val job = seedJob()
        sheetLoggerFactory.create(job.runToken, bufferRowNotes = false).logRowWarning(row, NOTE_WARNING)

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.skip("Chunk already processed"))
    }

    @Test
    fun `a retried chunk that has a success line is skipped`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val job = seedJob()
        transactor.callPrimary { session ->
            sheetLoggerFactory.create(job.runToken, bufferRowNotes = true)
                .logProductCreated(session, row, Token.generate<PRODUCT>(), isDraft = true)
        }

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.skip("Chunk already processed"))
    }

    @Test
    fun `a retried dry-run chunk that has its notes is skipped`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val job = seedJob(mode = DRY_RUN)
        sheetLoggerFactory.create(job.runToken, bufferRowNotes = true).apply {
            logRowWarning(row, NOTE_WARNING)
            logDryRunRowNotes(listOf(row))
        }

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.skip("Chunk already processed"))
        assertThat(findLogStatuses(job.importRunId)).containsExactly(ROW_WARNING)
    }

    @Test
    fun `a dead-lettered chunk that already wrote a note gets no error line`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val job = seedJob()
        sheetLoggerFactory.create(job.runToken, bufferRowNotes = false).logRowWarning(row, NOTE_WARNING)

        handler.onDeadLettered(job, JobRun.done(), deadLetterMetricTags())

        assertThat(findLogStatuses(job.importRunId)).containsExactly(ROW_WARNING)
    }

    @Test
    fun `a dead-lettered chunk with no log lines gets an error line`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val job = seedJob()

        handler.onDeadLettered(job, JobRun.done(), deadLetterMetricTags())

        assertThat(findLogStatuses(job.importRunId)).containsExactly(ERROR_INVALID_ROW)
    }

    @Test
    fun `handle passes a product group job's assigned photos to the processor`() {
        val passedAssignedImages = processorRecordsAssignedImages()

        handler.handle(seedJob().copy(assignedImages = ASSIGNED_IMAGES))

        assertThat(passedAssignedImages).containsExactly(ASSIGNED_IMAGES)
    }

    @Test
    fun `handle passes an express queue job's assigned photos to the processor`() {
        val passedAssignedImages = processorRecordsAssignedImages()
        val job = seedJob()

        handler.handle(
            ExpressQueueProductGroupImportJob(
                brandToken = job.brandToken,
                runToken = job.runToken,
                importRunId = job.importRunId,
                importType = job.importType,
                documentId = job.documentId,
                localeKey = job.localeKey,
                submittedByUserToken = job.submittedByUserToken,
                batchOperationToken = job.batchOperationToken,
                productCsvByteRange = job.productCsvByteRange,
                chunkMetadata = job.chunkMetadata,
                productCreationSource = job.productCreationSource,
                assignedImages = ASSIGNED_IMAGES,
            ),
        )

        assertThat(passedAssignedImages).containsExactly(ASSIGNED_IMAGES)
    }

    @Test
    fun `handle passes no assigned photos to the processor when the job has none`() {
        val passedAssignedImages = processorRecordsAssignedImages()

        handler.handle(seedJob())

        assertThat(passedAssignedImages).containsExactly(null)
    }

    @Test
    fun `handle preserves the N41 format after parsing the mapped sheet`() {
        val passedRows = mutableListOf<ProductOrOptionDataRow>()
        every {
            processor.processProductRowChunks(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            passedRows.addAll(firstArg<List<ProductOrOptionDataRow>>())
        }

        handler.handle(seedJob(linesheetType = N41_LINESHEET))

        assertThat(passedRows).containsExactly(row.copy(linesheetType = N41_LINESHEET))
    }

    private fun processorRecordsAssignedImages(): List<List<AssignedImage>?> {
        val passedAssignedImages = mutableListOf<List<AssignedImage>?>()
        every {
            processor.processProductRowChunks(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            passedAssignedImages += arg<List<AssignedImage>?>(ASSIGNED_IMAGES_ARG)
        }
        return passedAssignedImages
    }

    private fun processorWritesNoteForSavedGroup() {
        every {
            processor.processProductRowChunks(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            processedChunkCount++
            arg<ImportLogger>(IMPORT_LOGGER_ARG).apply {
                logRowWarning(row, NOTE_WARNING)
                logDryRunRowNotes(listOf(row))
            }
        }
    }

    private fun processorLogsNoteThenFails() {
        every {
            processor.processProductRowChunks(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            arg<ImportLogger>(IMPORT_LOGGER_ARG).logRowWarning(row, NOTE_WARNING)
            throw IllegalStateException(PROCESSING_ERROR)
        }
    }

    private fun startNewPass(job: ProductGroupImportJob): ProductGroupImportJob {
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        transactor.callPrimary { session ->
            CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
                session = session,
                importRunId = job.importRunId,
                limit = LOG_LIMIT,
                lastRowNum = null,
                lastId = null,
                fileLevelNotesAtRunLevel = false,
            ).forEach { session.delete(it) }
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findById(session, job.importRunId)
            dbBulkProductImportRun.batchOperationToken = batchOperationToken
            session.update(dbBulkProductImportRun)
        }
        return job.copy(batchOperationToken = batchOperationToken)
    }

    private fun seedChunkJobFromPreviousPass(): ProductGroupImportJob {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val userToken = transactor.callPrimaryReadOnly { session ->
            checkNotNull(BrandQueries.findByToken(session, brandToken).ownerUserToken)
        }
        val importRunId = transactor.callPrimary { session ->
            dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperationFactory.create(session, userToken).token,
                mode = DRY_RUN,
            ).apply { status = IN_PROGRESS }.id
        }
        return ProductGroupImportJob(
            brandToken = brandToken,
            runToken = runToken,
            importRunId = importRunId,
            importType = BULK_UPLOADER,
            documentId = DOCUMENT_ID,
            localeKey = LocaleKey.ENGLISH,
            submittedByUserToken = userToken,
            batchOperationToken = Token.generate<BATCH_OPERATION>(),
            productCsvByteRange = 0L..1L,
            chunkMetadata = ChunkMetadata(chunkKey = "chunk", rowNumbers = listOf(4)),
            productCreationSource = null,
        )
    }

    private fun seedJob(
        mode: Mode? = null,
        linesheetType: LinesheetConfigType = FAIRE_LINESHEET,
    ): ProductGroupImportJob {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        val runId = transactor.callPrimary { session ->
            dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = "test-doc",
                brandToken = brandToken,
                userToken = Token.generate<USER>(),
                type = BULK_UPLOADER,
                batchOperationToken = batchOperationToken,
                mode = mode,
                linesheetType = linesheetType,
            ).apply { status = IN_PROGRESS }.id
        }
        return ProductGroupImportJob(
            brandToken = brandToken,
            runToken = runToken,
            importRunId = runId,
            importType = BULK_UPLOADER,
            documentId = "test-doc",
            localeKey = LocaleKey.ENGLISH,
            submittedByUserToken = null,
            batchOperationToken = batchOperationToken,
            productCsvByteRange = 0L..1L,
            chunkMetadata = ChunkMetadata(chunkKey = PRODUCT_NAME, rowNumbers = listOf(row.rowNumber)),
            productCreationSource = null,
        )
    }

    private fun seedJobWithBatchItem(status: RunStatus): ProductGroupImportJob {
        val job = seedJob()
        return transactor.callPrimary { session ->
            val operation = dbBatchOperationFactory.create(
                session,
                Token.generate<USER>(),
                setOf(job.chunkMetadata.getKeyForBatchOperationItem()),
            )
            val run = CatalogsBulkProductImportRunQueries.findById(session, job.importRunId)
            run.batchOperationToken = operation.token
            run.status = status
            job.copy(batchOperationToken = operation.token)
        }
    }

    private fun assertClosedRunItemUntouched(job: ProductGroupImportJob) {
        val completedAt = transactor.callPrimaryReadOnly { session ->
            BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session,
                job.batchOperationToken,
                job.chunkMetadata.getKeyForBatchOperationItem(),
            ).completedAt
        }
        assertThat(completedAt).isNull()
        assertThat(findLogStatuses(job.importRunId)).isEmpty()
    }

    private fun deadLetterMetricTags(): JobHandler.DeadLetterMetricTags {
        return JobHandler.DeadLetterMetricTags(
            productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            jobPriority = JobPriority.LOW,
        )
    }

    private fun findLogStatuses(runId: Id<DbCatalogsBulkProductImportRun>): List<ImportStatus> {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
                session = session,
                importRunId = runId,
                limit = LOG_LIMIT,
                lastRowNum = null,
                lastId = null,
                fileLevelNotesAtRunLevel = false,
            ).map { it.status }
        }
    }
}
