package com.faire.catalogs.bulk_products

import com.faire.brand.FakeInternalBrandStateServiceApi
import com.faire.brand.FakeInternalBulkImportExportEmailServiceApi
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.ProductGroupImportJob
import com.faire.catalogs.bulk_products.service.StaleBulkProductImportRunCloser
import com.faire.catalogs.bulk_products.service.StaleRunCloseOutcome
import com.faire.catalogs.bulk_products.settings.BulkProductsMigratingSetting.BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_STALE_RUN_SWEEPER_261207
import com.faire.catalogs.bulk_products.task.StaleBulkProductImportRunSweeperTask
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.common.UrlFactory
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import com.faire.proto.data.BulkProductImportIssue.Code
import com.faire.proto.data.BulkProductImportIssue.Code.SYS_UNEXPECTED
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.MAPPING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val NOW = DateTime(2026, 12, 8, 0, 0, DateTimeZone.UTC)
private val CHUNK = ChunkMetadata(chunkKey = "p1", rowNumbers = listOf(7, 10))
private const val DOCUMENT_ID = "test-doc"
private const val OTHER_ITEM_TOKEN = "p2:8"
private const val THIRD_ITEM_TOKEN = "p3:9"
private const val LOST_CHUNK_MESSAGE = "Chunk lost; closed by the stale-run sweeper"
private const val BACKEND_OWNED_SEGMENT = "backend-owned"

private object StaleBulkProductImportRunSweeperTaskTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class StaleBulkProductImportRunSweeperTaskTest {
    @MiskTestModule
    private val module = StaleBulkProductImportRunSweeperTaskTestModule

    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var clock: TestClock

    @Inject private lateinit var settingsMutator: SettingsMutator

    @Inject private lateinit var runFactory: DbCatalogsBulkProductImportRun.Factory
    @Inject private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject private lateinit var jobPublisher: TestJobPublisher

    @Inject private lateinit var urlFactoryBuilderProvider: UrlFactory.Builder.Provider

    @Inject
    private lateinit var internalBulkImportExportEmailServiceApi: FakeInternalBulkImportExportEmailServiceApi

    @Inject private lateinit var internalBrandStateServiceApi: FakeInternalBrandStateServiceApi

    @Inject private lateinit var task: StaleBulkProductImportRunSweeperTask
    @Inject private lateinit var handler: ProductGroupImportJobHandler
    @Inject private lateinit var sourceChecker: BulkProductsServiceSourceChecker
    @Inject private lateinit var transitioner: BulkProductImportStateTransitioner
    @Inject private lateinit var importRunLogFactory: DbBulkProductImportRunLogFactory
    @Inject private lateinit var stringTranslator: StringTranslator

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_STALE_RUN_SWEEPER_261207, true)
        settingsMutator.writeConfiguration(BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304) {
            segments {
                testSegment(BACKEND_OWNED_SEGMENT) { directValue = false }
                default { directValue = true }
            }
        }
    }

    @Test
    fun `closes a run whose last item finished over 24 hours ago`() {
        val run = seedRun(itemTokens = setOf(CHUNK.getKeyForBatchOperationItem(), OTHER_ITEM_TOKEN, THIRD_ITEM_TOKEN))
        completeItems(run, NOW.minusHours(25), OTHER_ITEM_TOKEN)

        sweep()

        assertThat(status(run)).isEqualTo(COMPLETE)
        with(items(run).getValue(CHUNK.getKeyForBatchOperationItem())) {
            assertThat(completedAt).isEqualTo(NOW)
            assertThat(errorMessage).isEqualTo(LOST_CHUNK_MESSAGE)
        }
        assertThat(items(run).getValue(THIRD_ITEM_TOKEN).errorMessage).isEqualTo(LOST_CHUNK_MESSAGE)
        assertThat(logs(run)).hasSize(2).allSatisfy { error ->
            assertThat(error.status).isEqualTo(ERROR_INVALID_ROW)
            assertThat(error.rowNumber).isNull()
            assertThat(error.rootEntityToken).isNull()
            assertThat(error.errorCode).isEqualTo(SYS_UNEXPECTED)
            assertThat(error.statusMessage).contains("A product group could not be processed.")
        }
        val hasEntityLevelLogs = transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
                session,
                importRunId = run.id,
                limit = 10,
                lastRowNum = null,
                lastId = null,
                fileLevelNotesAtRunLevel = false,
            ).isNotEmpty()
        }
        assertThat(hasEntityLevelLogs).isFalse()
        assertThat(jobPublisher.publishedJobs<OrderProductsJob>()).containsExactly(OrderProductsJob(run.id))
        assertThat(jobPublisher.delayedJobs<CreateBulkProductImportRunOverviewJob>()).containsExactly(
            CreateBulkProductImportRunOverviewJob(importRunId = run.id, batchOperationToken = run.batchToken),
        )
        val email = internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests.single()
        with(email.emailData!!) {
            assertThat(bulkProductImportRunToken).isEqualTo(run.token.id)
            assertThat(productsWithErrorsCount).isEqualTo(2L)
            assertThat(fileIsInvalid).isFalse()
        }
    }

    @Test
    fun `leaves a stale run owned by the backend untouched`() {
        val run = seedRun()
        settingsMutator.override(
            identifier = run.brandToken,
            setting = BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304,
            overrideBucketName = BACKEND_OWNED_SEGMENT,
        )

        sweep()

        assertThat(status(run)).isEqualTo(IN_PROGRESS)
        assertThat(items(run).values.single().completedAt).isNull()
        assertThat(logs(run)).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
    }

    @Test
    fun `does not complete a run that closed after preparing its lost items`() {
        val run = seedRun()

        val outcome = closeAfterPreparing(run) { session ->
            CatalogsBulkProductImportRunQueries.findById(session, run.id).status = COMPLETE
        }

        assertThat(outcome).isEqualTo(StaleRunCloseOutcome.SKIPPED)
        assertThat(status(run)).isEqualTo(COMPLETE)
        assertThat(items(run).values.single().errorMessage).isEqualTo(LOST_CHUNK_MESSAGE)
        assertThat(jobPublisher.publishedJobs<OrderProductsJob>()).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
    }

    @Test
    fun `does not fail an unchunked run that changed passes after preparation`() {
        val run = seedRun(status = SUBMITTED, itemTokens = setOf())
        val nextBatchToken = Token.generate<BATCH_OPERATION>()

        val outcome = closeAfterPreparing(run) { session ->
            CatalogsBulkProductImportRunQueries.findById(session, run.id).batchOperationToken = nextBatchToken
        }

        assertThat(outcome).isEqualTo(StaleRunCloseOutcome.SKIPPED)
        assertThat(status(run)).isEqualTo(SUBMITTED)
        assertThat(items(run)).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
    }

    @Test
    fun `leaves a run with recent item progress open`() {
        val run = seedRun(itemTokens = setOf(CHUNK.getKeyForBatchOperationItem(), OTHER_ITEM_TOKEN))
        completeItems(run, NOW.minusHours(2), OTHER_ITEM_TOKEN)

        sweep()

        assertThat(status(run)).isEqualTo(IN_PROGRESS)
        assertThat(items(run).getValue(CHUNK.getKeyForBatchOperationItem()).completedAt).isNull()
        assertThat(logs(run)).isEmpty()
    }

    @Test
    fun `completes a run whose items all finished`() {
        val run = seedRun()
        val completedAt = NOW.minusHours(25)
        completeItems(run, completedAt, CHUNK.getKeyForBatchOperationItem())

        sweep()

        assertThat(status(run)).isEqualTo(COMPLETE)
        with(items(run).values.single()) {
            assertThat(this.completedAt).isEqualTo(completedAt)
            assertThat(errorMessage).isNull()
        }
        assertThat(logs(run)).isEmpty()
    }

    @Test
    fun `fails a submitted run with no items`() {
        val run = seedRun(status = SUBMITTED, itemTokens = setOf())

        sweep()

        assertThat(status(run)).isEqualTo(COMPLETE)
        assertThat(items(run).getValue(DOCUMENT_ID).errorMessage)
            .isEqualTo("Upload stopped before its products were processed")
        assertThat(jobPublisher.publishedJobs<OrderProductsJob>()).isEmpty()
    }

    @Test
    fun `skips success if another worker completes the run after the pass recheck`() {
        val run = seedRun()
        completeItems(run, NOW.minusHours(25), CHUNK.getKeyForBatchOperationItem())

        assertThat(closeWithCompletionAfterPassRecheck(run)).isEqualTo(StaleRunCloseOutcome.SKIPPED)
        assertThat(jobPublisher.publishedJobs<OrderProductsJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobs<CreateBulkProductImportRunOverviewJob>()).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
    }

    @Test
    fun `skips failure if another worker completes the run after the pass recheck`() {
        val run = seedRun(status = SUBMITTED, itemTokens = setOf())

        assertThat(closeWithCompletionAfterPassRecheck(run)).isEqualTo(StaleRunCloseOutcome.SKIPPED)
        assertThat(items(run)).isEmpty()
        assertThat(jobPublisher.delayedJobs<CreateBulkProductImportRunOverviewJob>()).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
    }

    @Test
    fun `ignores pending and mapping runs`() {
        val pending = seedRun(status = PENDING)
        val mapping = seedRun(status = MAPPING)

        sweep()

        assertThat(status(pending)).isEqualTo(PENDING)
        assertThat(status(mapping)).isEqualTo(MAPPING)
        assertThat(items(pending).values.single().completedAt).isNull()
        assertThat(items(mapping).values.single().completedAt).isNull()
    }

    @Test
    fun `ignores runs outside the lookback window`() {
        val run = seedRun(updatedAt = NOW.minusDays(15))

        sweep()

        assertThat(status(run)).isEqualTo(IN_PROGRESS)
        assertThat(items(run).values.single().completedAt).isNull()
    }

    @Test
    fun `throttles repeated errors and keeps sweeping after close failures`() {
        val firstBroken = seedRun(updatedAt = NOW.minusHours(32), missingOperation = true)
        val secondBroken = seedRun(updatedAt = NOW.minusHours(31), missingOperation = true)
        val healthy = seedRun()

        sweep()

        assertThat(TestErrorAppender.takeLastMessagesContaining("Failed to close stale bulk product import run"))
            .hasSize(1)
        assertThat(status(firstBroken)).isEqualTo(IN_PROGRESS)
        assertThat(status(secondBroken)).isEqualTo(IN_PROGRESS)
        assertThat(status(healthy)).isEqualTo(COMPLETE)
    }

    @Test
    fun `a dry run closes to pending only once`() {
        val run = seedRun(mode = DRY_RUN)

        sweep()
        assertThat(status(run)).isEqualTo(PENDING)
        clock.setNow(NOW.plusHours(25))
        task.doWork()

        assertThat(status(run)).isEqualTo(PENDING)
        assertThat(logs(run)).hasSize(1)
        assertThat(jobPublisher.delayedJobs<CreateBulkProductImportRunOverviewJob>()).hasSize(1)
        assertThat(jobPublisher.publishedJobs<OrderProductsJob>()).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
    }

    @Test
    fun `reports each lost item even when its token has no row suffix`() {
        val run = seedRun(itemTokens = setOf(DOCUMENT_ID, "123"))

        sweep()

        assertThat(status(run)).isEqualTo(COMPLETE)
        assertThat(items(run).values).allSatisfy { assertThat(it.errorMessage).isEqualTo(LOST_CHUNK_MESSAGE) }
        assertThat(logs(run)).hasSize(2).allSatisfy { error ->
            assertThat(error.status).isEqualTo(ERROR_INVALID_ROW)
            assertThat(error.rowNumber).isNull()
            assertThat(error.rootEntityToken).isNull()
        }
    }

    @Test
    fun `skips a chunk that arrives after its run was swept`() {
        val run = seedRun()
        sweep()
        val job = ProductGroupImportJob(
            brandToken = run.brandToken,
            runToken = run.token,
            importRunId = run.id,
            importType = BULK_UPLOADER,
            documentId = DOCUMENT_ID,
            localeKey = LocaleKey.ENGLISH,
            submittedByUserToken = null,
            batchOperationToken = run.batchToken,
            productCsvByteRange = 0L..1L,
            chunkMetadata = CHUNK,
            productCreationSource = null,
        )

        assertThat(handler.handle(job)).isEqualTo(
            JobRun.skip("Chunk's bulk import run is no longer in progress (status=COMPLETE)"),
        )
        assertThat(items(run).values.single().errorMessage).isEqualTo(LOST_CHUNK_MESSAGE)
        assertThat(jobPublisher.publishedJobs<OrderProductsJob>()).hasSize(1)
        assertThat(jobPublisher.delayedJobs<CreateBulkProductImportRunOverviewJob>()).hasSize(1)
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).hasSize(1)
    }

    @Test
    fun `does nothing when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_STALE_RUN_SWEEPER_261207, false)
        val run = seedRun()

        sweep()

        assertThat(status(run)).isEqualTo(IN_PROGRESS)
        assertThat(items(run).values.single().completedAt).isNull()
    }

    @Test
    fun `retries completion without waiting when only the sweeper finished an item recently`() {
        val run = seedRun()
        val failedAt = NOW.minusHours(1)
        clock.setNow(failedAt)
        transactor.callPrimary { session ->
            BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session,
                run.batchToken,
                CHUNK.getKeyForBatchOperationItem(),
            ).fail(clock, LOST_CHUNK_MESSAGE)
        }

        sweep()

        assertThat(status(run)).isEqualTo(COMPLETE)
        assertThat(items(run).values.single().completedAt).isEqualTo(failedAt)
        assertThat(logs(run)).isEmpty()
    }

    @Test
    fun `reaches stale runs after a full page of runs with recent progress`() {
        val newerButStale = seedRun(updatedAt = NOW.minusHours(29))
        repeat(51) {
            val active = seedRun(itemTokens = setOf(CHUNK.getKeyForBatchOperationItem(), OTHER_ITEM_TOKEN))
            completeItems(active, NOW.minusHours(1), OTHER_ITEM_TOKEN)
        }

        sweep()

        assertThat(status(newerButStale)).isEqualTo(COMPLETE)
        assertThat(jobPublisher.publishedJobs<OrderProductsJob>()).containsExactly(OrderProductsJob(newerButStale.id))
    }

    private fun seedRun(
        status: ImportStatus = IN_PROGRESS,
        mode: Mode = COMMIT,
        updatedAt: DateTime = NOW.minusHours(30),
        itemTokens: Set<String> = setOf(CHUNK.getKeyForBatchOperationItem()),
        missingOperation: Boolean = false,
    ): SeededRun {
        clock.setNow(updatedAt)
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()
        internalBrandStateServiceApi.setBrandState(brandToken, Brand.State.NEW)
        return transactor.callPrimary { session ->
            val batchToken = if (missingOperation) {
                Token.generate<BATCH_OPERATION>()
            } else {
                batchOperationFactory.create(session, userToken, itemTokens).token
            }
            val run = runFactory.create(
                session = session,
                token = Token.generate(),
                documentId = DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = batchToken,
                mode = mode,
            )
            run.status = status
            SeededRun(run.id, run.token, run.brandToken, batchToken)
        }
    }

    private fun completeItems(run: SeededRun, at: DateTime, vararg tokens: String) {
        clock.setNow(at)
        val url = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).brandProducts()
        transactor.callPrimary { session ->
            BatchOperationItemQueries.findByBatchOperationAndItemTokens(session, run.batchToken, tokens.toList())
                .values.forEach { it.complete(clock, url) }
        }
    }

    private fun sweep() {
        clock.setNow(NOW)
        task.doWork()
    }

    private fun closeAfterPreparing(run: SeededRun, updatePass: (WriteSession) -> Unit): StaleRunCloseOutcome {
        val primary = transactor
        val concurrentTransactor = object : Transactor by primary {
            override fun <T> callPrimary(retryStrategy: TransactionRetryStrategy, block: KSessionCall<T>): T {
                val preparedRun = primary.callPrimary(retryStrategy, block)
                primary.callPrimary(block = updatePass)
                return preparedRun
            }
        }
        return close(run, concurrentTransactor)
    }

    private fun closeWithCompletionAfterPassRecheck(run: SeededRun): StaleRunCloseOutcome {
        val primary = transactor
        val concurrentTransactor = object : Transactor by primary {
            override fun <T> callPrimaryReadOnly(
                retryStrategy: TransactionRetryStrategy,
                block: KReadOnlySessionCall<T>,
            ): T {
                val checkedPass = primary.callPrimaryReadOnly(retryStrategy, block)
                primary.callPrimary { session ->
                    val dbRun = CatalogsBulkProductImportRunQueries.findById(session, run.id)
                    dbRun.status = COMPLETE
                    session.update(dbRun)
                }
                return checkedPass
            }
        }
        return close(run, concurrentTransactor)
    }

    private fun close(run: SeededRun, closerTransactor: Transactor): StaleRunCloseOutcome {
        clock.setNow(NOW)
        return StaleBulkProductImportRunCloser(
            transactor = closerTransactor,
            clock = clock,
            bulkProductsServiceSourceChecker = sourceChecker,
            transitioner = transitioner,
            importRunLogFactory = importRunLogFactory,
            stringTranslator = stringTranslator,
            jobPublisher = jobPublisher,
        ).close(run.id, NOW.minusHours(24))
    }

    private fun status(run: SeededRun): ImportStatus {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findById(session, run.id).status
        }
    }

    private fun items(run: SeededRun): Map<String, ItemResult> {
        return transactor.callPrimaryReadOnly { session ->
            BatchOperationItemQueries.findByOperationToken(
                session,
                userToken = null,
                operationToken = run.batchToken,
                completedOnly = false,
                page = 1,
                limit = 10,
            ).associate { it.itemToken to ItemResult(it.completedAt, it.errorMessage) }
        }
    }

    private fun logs(run: SeededRun): List<RunError> {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findRunLevelLogsByBulkProductImportRun(
                session,
                importRunToken = run.token,
                fileLevelNotesAtRunLevel = false,
            ).map { RunError(it.status, it.rowNumber, it.rootEntityToken, it.errorCode, it.statusMessage) }
        }
    }

    private data class ItemResult(val completedAt: DateTime?, val errorMessage: String?)

    private data class RunError(
        val status: BulkProductImportRunLog.ImportStatus,
        val rowNumber: Int?,
        val rootEntityToken: String?,
        val errorCode: Code?,
        val statusMessage: String?,
    )

    private data class SeededRun(
        val id: Id<DbCatalogsBulkProductImportRun>,
        val token: Token<BULK_PRODUCT_IMPORT_RUN>,
        val brandToken: Token<BRAND>,
        val batchToken: Token<BATCH_OPERATION>,
    )
}
