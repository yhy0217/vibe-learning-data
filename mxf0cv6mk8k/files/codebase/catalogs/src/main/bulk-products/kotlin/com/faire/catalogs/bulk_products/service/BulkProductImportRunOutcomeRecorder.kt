package com.faire.catalogs.bulk_products.service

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
import com.faire.core.observability.metrics.MetricLabel
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRunOverview

internal data class CompletedImportRunOutcome(
    val importType: BulkProductImportRun.ImportType,
    val mode: BulkProductImportRun.Mode,
    val linesheetType: BulkProductImportRun.LinesheetConfigType,
    val overview: BulkProductImportRunOverview,
)

internal object BulkProductImportRunOutcomeRecorder {
    private val SUCCEEDED_OUTCOMES = listOf(
        Outcome.CREATED,
        Outcome.CREATED_DRAFT,
        Outcome.UPDATED,
        Outcome.UNCHANGED,
        Outcome.DELETED,
    )

    fun recordOutcome(run: CompletedImportRunOutcome) {
        val overview = run.overview
        val runLabels = arrayOf<MetricLabel<BulkProductImportRunLabelScope, *>>(
            IMPORT_TYPE withValue run.importType,
            MODE withValue run.mode,
            LINESHEET_TYPE withValue run.linesheetType,
        )
        val productCounts = mapOf(
            Outcome.CREATED to overview.productsCreatedCount,
            Outcome.CREATED_DRAFT to overview.productsDraftCreatedCount,
            Outcome.UPDATED to overview.productsUpdatedCount,
            Outcome.UNCHANGED to overview.productsUnchangedCount,
            Outcome.DELETED to overview.productsDeletedCount,
            Outcome.ERROR to overview.productsWithErrorsCount,
            Outcome.WARNING to overview.productsWithWarningsCount,
            Outcome.LISTING_QUALITY_ISSUE to overview.productsWithQualityIssuesCount,
        ).mapValues { (_, count) -> count ?: 0L }

        for ((outcome, count) in productCounts) {
            if (count > 0L) {
                BulkProductImportRunProductsMetric.record(count, *runLabels, OUTCOME withValue outcome)
            }
        }

        BulkProductImportRunCompletedMetric.increment(
            *runLabels,
            RESULT withValue resultOf(fileIsInvalid = overview.fileIsInvalid == true, productCounts = productCounts),
        )
    }

    private fun resultOf(fileIsInvalid: Boolean, productCounts: Map<Outcome, Long>): Result {
        val succeededCount = SUCCEEDED_OUTCOMES.sumOf { productCounts.getValue(it) }
        return when {
            fileIsInvalid -> Result.FILE_INVALID
            productCounts.getValue(Outcome.ERROR) == 0L -> Result.NO_ERRORS
            succeededCount == 0L -> Result.ALL_PRODUCTS_ERRORED
            else -> Result.SOME_PRODUCTS_ERRORED
        }
    }
}
