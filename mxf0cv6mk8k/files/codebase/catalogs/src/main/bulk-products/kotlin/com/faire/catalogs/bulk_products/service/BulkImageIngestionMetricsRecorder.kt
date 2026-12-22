package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.metrics.BulkImageBatchFileMetric
import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric
import com.faire.catalogs.bulk_products.metrics.BulkImageIngestionLabelScope.Labels.CORE_IMPROVEMENTS
import com.faire.catalogs.bulk_products.metrics.BulkImageIngestionLabelScope.Labels.DRY_RUN
import com.faire.catalogs.bulk_products.metrics.BulkImageMatchMetric
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.SaveImageResult

/**
 * Turns image ingestion outcomes into metric label values, so the bulk image metrics are tagged the same way wherever
 * an outcome is recorded.
 */
internal object BulkImageIngestionMetricsRecorder {
    fun recordMatch(path: BulkImageMatchMetric.Path, coreImprovementsEnabled: Boolean, dryRun: Boolean) {
        BulkImageMatchMetric.increment(
            BulkImageMatchMetric.Labels.PATH withValue path,
            CORE_IMPROVEMENTS withValue coreImprovementsEnabled,
            DRY_RUN withValue dryRun,
        )
    }

    fun recordDownload(
        hostClass: BulkImageDownloadMetric.HostClass,
        failureReason: BulkImageFailureReason?,
        coreImprovementsEnabled: Boolean,
        dryRun: Boolean,
    ) {
        val outcome = if (failureReason == null) {
            BulkImageDownloadMetric.Outcome.SUCCEEDED
        } else {
            BulkImageDownloadMetric.Outcome.FAILED
        }
        BulkImageDownloadMetric.increment(
            BulkImageDownloadMetric.Labels.OUTCOME withValue outcome,
            BulkImageDownloadMetric.Labels.REASON withValue failureReason,
            BulkImageDownloadMetric.Labels.HOST_CLASS withValue hostClass,
            CORE_IMPROVEMENTS withValue coreImprovementsEnabled,
            DRY_RUN withValue dryRun,
        )
    }

    fun recordImageBatchFile(result: SaveImageResult, coreImprovementsEnabled: Boolean) {
        val failure = result as? SaveImageResult.Error
        val outcome = if (failure == null) BulkImageBatchFileMetric.Outcome.SAVED else BulkImageBatchFileMetric.Outcome.REJECTED
        BulkImageBatchFileMetric.increment(
            BulkImageBatchFileMetric.Labels.OUTCOME withValue outcome,
            BulkImageBatchFileMetric.Labels.REASON withValue failure?.reason,
            CORE_IMPROVEMENTS withValue coreImprovementsEnabled,
        )
    }
}
