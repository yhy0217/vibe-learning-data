package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunCompletedMetric
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunCompletedMetric.Labels.RESULT
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunCompletedMetric.Result
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunLabelScope
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunLabelScope.Labels.IMPORT_TYPE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunLabelScope.Labels.LINESHEET_TYPE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunLabelScope.Labels.MODE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunProductsMetric
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunProductsMetric.Labels.OUTCOME
import com.faire.catalogs.bulk_products.metrics.BulkProductImportRunProductsMetric.Outcome
import com.faire.catalogs.bulk_products.service.BulkProductImportRunOutcomeRecorder
import com.faire.catalogs.bulk_products.service.CompletedImportRunOutcome
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.MetricLabel
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRunOverview
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val RUN_LABELS = arrayOf<MetricLabel<BulkProductImportRunLabelScope, *>>(
    IMPORT_TYPE withValue BULK_UPLOADER,
    MODE withValue COMMIT,
    LINESHEET_TYPE withValue FAIRE_LINESHEET,
)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ExtendWith(TestMetricsExtension::class)
internal class BulkProductImportRunOutcomeRecorderTest {
    @Test
    fun `records product counts per outcome and skips empty outcomes`() {
        BulkProductImportRunOutcomeRecorder.recordOutcome(
            completedRun(
                productsCreatedCount = 3L,
                productsUpdatedCount = 2L,
                productsWithErrorsCount = 1L,
                productsWithWarningsCount = 4L,
            ),
        )

        productsMetric(Outcome.CREATED).hasCountOf(3)
        productsMetric(Outcome.UPDATED).hasCountOf(2)
        productsMetric(Outcome.ERROR).hasCountOf(1)
        productsMetric(Outcome.WARNING).hasCountOf(4)
        productsMetric(Outcome.UNCHANGED).recordedNoMetrics()
        productsMetric(Outcome.CREATED_DRAFT).recordedNoMetrics()
    }

    @Test
    fun `run without errors is recorded as no errors`() {
        BulkProductImportRunOutcomeRecorder.recordOutcome(completedRun(productsUnchangedCount = 5L, productsWithWarningsCount = 1L))

        assertRunResult(Result.NO_ERRORS)
    }

    @Test
    fun `run where every product errored is recorded as all products errored`() {
        BulkProductImportRunOutcomeRecorder.recordOutcome(completedRun(productsWithErrorsCount = 13L, productsWithWarningsCount = 2L))

        assertRunResult(Result.ALL_PRODUCTS_ERRORED)
    }

    @Test
    fun `run with some errored products is recorded as some products errored`() {
        BulkProductImportRunOutcomeRecorder.recordOutcome(completedRun(productsUpdatedCount = 10L, productsWithErrorsCount = 1L))

        assertRunResult(Result.SOME_PRODUCTS_ERRORED)
    }

    @Test
    fun `invalid file is recorded as file invalid`() {
        BulkProductImportRunOutcomeRecorder.recordOutcome(completedRun(fileIsInvalid = true, productsWithErrorsCount = 1L))

        assertRunResult(Result.FILE_INVALID)
    }

    private fun completedRun(
        productsCreatedCount: Long = 0L,
        productsUpdatedCount: Long = 0L,
        productsUnchangedCount: Long = 0L,
        productsWithErrorsCount: Long = 0L,
        productsWithWarningsCount: Long = 0L,
        fileIsInvalid: Boolean = false,
    ): CompletedImportRunOutcome = CompletedImportRunOutcome(
        importType = BULK_UPLOADER,
        mode = COMMIT,
        linesheetType = FAIRE_LINESHEET,
        overview = BulkProductImportRunOverview(
            productsCreatedCount = productsCreatedCount,
            productsDraftCreatedCount = 0L,
            productsUpdatedCount = productsUpdatedCount,
            productsUnchangedCount = productsUnchangedCount,
            productsDeletedCount = 0L,
            productsWithErrorsCount = productsWithErrorsCount,
            productsWithWarningsCount = productsWithWarningsCount,
            productsWithQualityIssuesCount = 0L,
            fileIsInvalid = fileIsInvalid,
        ),
    )

    private fun productsMetric(outcome: Outcome): MetricAssert.CounterAssert<BulkProductImportRunProductsMetric, Long> =
        assertThatMetric(BulkProductImportRunProductsMetric).withLabels(*RUN_LABELS, OUTCOME withValue outcome)

    private fun assertRunResult(result: Result) {
        assertThatMetric(BulkProductImportRunCompletedMetric)
            .withLabels(*RUN_LABELS, RESULT withValue result)
            .hasCountOf(1)
    }
}
