package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverviewTable
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunCompletedMetric
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunCompletedMetric.Labels.RESULT
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunCompletedMetric.Result.ALL_PRODUCTS_ERRORED
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunLabelScope
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunLabelScope.Labels.IMPORT_TYPE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunLabelScope.Labels.LINESHEET_TYPE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunLabelScope.Labels.MODE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunProductsMetric
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunProductsMetric.Labels.OUTCOME
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunProductsMetric.Outcome.ERROR
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.MetricLabel
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val OVERVIEW_TEST_DOCUMENT_ID = "doc-overview-test"
private const val OVERVIEW_TEST_ERROR_MESSAGE = "overview test error"
private const val OVERVIEW_TEST_WARNING_MESSAGE = "overview test warning"
private const val OVERVIEW_TEST_TRUNCATION_MESSAGE = "overview test truncation"
private const val OVERVIEW_TEST_ROW_KEY = "Overview Product"
private const val OVERVIEW_TEST_ROW_NUMBER = 4

private object CreateBulkProductImportRunOverviewJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CreateBulkProductImportRunOverviewJobHandlerTest {
    @MiskTestModule
    private val module = CreateBulkProductImportRunOverviewJobHandlerTestModule

    @Inject
    private lateinit var handler: CreateBulkProductImportRunOverviewJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBulkProductImportRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject
    private lateinit var dbBulkProductImportRunOverviewFactory: DbCatalogsBulkProductImportRunOverview.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `handle skips while import run is submitted`() {
        val importRunId = seedImportRun(status = SUBMITTED).importRunId

        val result = handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(hasOverview(importRunId)).isFalse()
    }

    @Test
    fun `handle skips while import run is in progress`() {
        val importRunId = seedImportRun(status = IN_PROGRESS).importRunId

        val result = handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(hasOverview(importRunId)).isFalse()
    }

    @Test
    fun `handle replaces an existing overview for a finished pass`() {
        val importRunId = seedImportRun(status = PENDING).importRunId
        seedRowErrorLog(importRunId)
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            dbBulkProductImportRunOverviewFactory.create(
                session = session,
                bulkProductImportRun = dbRun,
                productsCreatedCount = 0L,
                productsDraftCreatedCount = 0L,
                productsUpdatedCount = 0L,
                productsUnchangedCount = 0L,
                productsWithErrorsCount = 99L,
                productsDeletedCount = 0L,
                productsWithWarningsCount = 0L,
                productsWithQualityIssuesCount = 0L,
                fileIsInvalid = false,
            )
        }

        handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))

        assertThat(overviewCounts(importRunId).single().productsWithErrorsCount).isEqualTo(1L)
    }

    @Test
    fun `handle skips when job batch token no longer matches the run`() {
        val seeded = seedImportRun(status = PENDING)
        seedRowErrorLog(seeded.importRunId)
        val staleBatchToken = seeded.batchOperationToken
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, seeded.importRunId)
            dbRun.batchOperationToken = Token.generate()
            session.update(dbRun)
        }

        val result = handler.handle(
            CreateBulkProductImportRunOverviewJob(
                importRunId = seeded.importRunId,
                batchOperationToken = staleBatchToken,
            ),
        )

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(hasOverview(seeded.importRunId)).isFalse()
    }

    @Test
    fun `handle leaves the file-level note out of the warning count when core improvements are on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val importRunId = seedImportRun(status = PENDING).importRunId
        seedRowWarningAndTruncationLogs(importRunId)

        handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))

        assertThat(persistedWarningCount(importRunId)).isEqualTo(1L)
    }

    @Test
    fun `handle counts the file-level note as a warning when core improvements are off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val importRunId = seedImportRun(status = PENDING).importRunId
        seedRowWarningAndTruncationLogs(importRunId)

        handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))

        assertThat(persistedWarningCount(importRunId)).isEqualTo(2L)
    }

    @Test
    fun `handle records outcome metrics once the run is complete`() {
        val importRunId = seedImportRun(status = COMPLETE, mode = COMMIT).importRunId
        seedRowErrorLog(importRunId)

        handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))

        errorProductsMetric(COMMIT).hasCountOf(1)
        allErroredRunsMetric(COMMIT).hasCountOf(1)
    }

    @Test
    fun `handle records outcome metrics only once when the overview job runs again for the same pass`() {
        val importRunId = seedImportRun(status = COMPLETE, mode = COMMIT).importRunId
        seedRowErrorLog(importRunId)

        handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))
        handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))

        errorProductsMetric(COMMIT).hasCountOf(1)
        allErroredRunsMetric(COMMIT).hasCountOf(1)
    }

    @Test
    fun `handle does not record outcome metrics for a dry run pass that returns to pending`() {
        val importRunId = seedImportRun(status = PENDING).importRunId
        seedRowErrorLog(importRunId)

        handler.handle(CreateBulkProductImportRunOverviewJob(importRunId))

        errorProductsMetric(DRY_RUN).recordedNoMetrics()
        allErroredRunsMetric(DRY_RUN).recordedNoMetrics()
    }

    private data class SeededImportRun(
        val importRunId: Id<DbCatalogsBulkProductImportRun>,
        val batchOperationToken: Token<BATCH_OPERATION>,
    )

    private fun seedImportRun(
        status: ImportStatus,
        mode: Mode = DRY_RUN,
    ): SeededImportRun {
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        return transactor.callPrimary { session ->
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = Token.generate<BULK_PRODUCT_IMPORT_RUN>(),
                brandToken = Token.generate<BRAND>(),
                documentId = OVERVIEW_TEST_DOCUMENT_ID,
                userToken = Token.generate<USER>(),
                type = BULK_UPLOADER,
                batchOperationToken = batchOperationToken,
                mode = mode,
            )
            dbRun.status = status
            SeededImportRun(
                importRunId = dbRun.id,
                batchOperationToken = batchOperationToken,
            )
        }
    }

    private fun seedRowErrorLog(importRunId: Id<DbCatalogsBulkProductImportRun>) {
        transactor.callPrimary { session ->
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = CatalogsBulkProductImportRunQueries.findById(session, importRunId).token,
                rowNumber = 4,
                error = BulkImportError(
                    localizedMessage = OVERVIEW_TEST_ERROR_MESSAGE,
                    englishMessage = OVERVIEW_TEST_ERROR_MESSAGE,
                ),
            )
        }
    }

    private fun seedRowWarningAndTruncationLogs(importRunId: Id<DbCatalogsBulkProductImportRun>) {
        transactor.callPrimary { session ->
            val runToken = CatalogsBulkProductImportRunQueries.findById(session, importRunId).token
            dbBulkProductImportRunLogFactory.createRowWarningLog(
                session = session,
                bulkProductImportRunToken = runToken,
                rowNumber = OVERVIEW_TEST_ROW_NUMBER,
                rowKey = OVERVIEW_TEST_ROW_KEY,
                statusMessage = OVERVIEW_TEST_WARNING_MESSAGE,
            )
            dbBulkProductImportRunLogFactory.createRowWarningLog(
                session = session,
                bulkProductImportRunToken = runToken,
                rowNumber = OVERVIEW_TEST_ROW_NUMBER + 1,
                statusMessage = OVERVIEW_TEST_TRUNCATION_MESSAGE,
                englishStatusMessage = OVERVIEW_TEST_TRUNCATION_MESSAGE,
            )
        }
    }

    private fun persistedWarningCount(importRunId: Id<DbCatalogsBulkProductImportRun>): Long {
        return overviewCounts(importRunId).single().productsWithWarningsCount
    }

    private fun runLabels(
        mode: Mode,
    ): Array<MetricLabel<BulkProductImportRunLabelScope, *>> = arrayOf<MetricLabel<BulkProductImportRunLabelScope, *>>(
        IMPORT_TYPE withValue BULK_UPLOADER,
        MODE withValue mode,
        LINESHEET_TYPE withValue FAIRE_LINESHEET,
    )

    private fun errorProductsMetric(mode: Mode): MetricAssert.CounterAssert<BulkProductImportRunProductsMetric, Long> =
        MetricAssert.assertThatMetric(BulkProductImportRunProductsMetric)
            .withLabels(*runLabels(mode), OUTCOME withValue ERROR)

    private fun allErroredRunsMetric(mode: Mode): MetricAssert.CounterAssert<BulkProductImportRunCompletedMetric, Long> =
        MetricAssert.assertThatMetric(BulkProductImportRunCompletedMetric)
            .withLabels(*runLabels(mode), RESULT withValue ALL_PRODUCTS_ERRORED)

    private fun hasOverview(importRunId: Id<DbCatalogsBulkProductImportRun>): Boolean {
        return overviewCounts(importRunId).isNotEmpty()
    }

    private fun overviewCounts(importRunId: Id<DbCatalogsBulkProductImportRun>): List<OverviewCounts> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogsBulkProductImportRunOverviewTable) { overviews ->
                val importRuns = join(overviews.bulkProductImportRun)
                addEq(importRuns.id, importRunId)
            }.list().map { overview ->
                OverviewCounts(
                    productsWithErrorsCount = overview.productsWithErrorsCount,
                    productsWithWarningsCount = overview.productsWithWarningsCount,
                )
            }
        }
    }

    private data class OverviewCounts(
        val productsWithErrorsCount: Long,
        val productsWithWarningsCount: Long,
    )
}
